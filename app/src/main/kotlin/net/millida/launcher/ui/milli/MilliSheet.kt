package net.millida.launcher.ui.milli

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import net.millida.launcher.core.catalog.AiBuilder
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.i18n.trText
import net.millida.launcher.core.milli.Milli
import net.millida.launcher.core.milli.MilliClient
import net.millida.launcher.core.milli.MilliErrorKind
import net.millida.launcher.core.milli.MilliItem
import net.millida.launcher.core.milli.MilliMessage
import net.millida.launcher.core.milli.MilliPack
import net.millida.launcher.core.milli.MilliPlanCard
import net.millida.launcher.ui.MBadge
import net.millida.launcher.ui.MBottomSheet
import net.millida.launcher.ui.MBusyCard
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MChip
import net.millida.launcher.ui.MDivider
import net.millida.launcher.ui.MField
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MListRow
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MRemoteImage
import net.millida.launcher.ui.MSecondaryButton
import net.millida.launcher.ui.MSignInGate
import net.millida.launcher.ui.MTextButton
import net.millida.launcher.ui.MToggle
import net.millida.launcher.ui.MillidaCut
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.catalog.ModpackJob
import net.millida.launcher.ui.millida
import net.millida.launcher.ui.pixelSurface

/** Example requests for an empty chat when the server sent no greeting. */
private val EXAMPLES: List<String>
    get() = listOf(tr("Хоррор с зомби на 1.20.1"), tr("Техно и заводы"), tr("Уютная ферма с едой"), tr("Магия и данжи"))

/**
 * Milli, the chat pack builder (desktop MilliDock): what the player wants in
 * words, a plan to accept, the pack to tick through and install on the phone.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MilliSheet(
    milli: MilliModel,
    state: MilliState,
    signedIn: Boolean,
    job: ModpackJob?,
    onSignIn: () -> Unit,
    onPlus: () -> Unit,
) {
    val colors = millida
    MBottomSheet(onDismiss = milli::close, title = tr("Милли")) {
        if (!signedIn) {
            MSignInGate(onSignIn = onSignIn, title = tr("Войди в аккаунт Millida"))
            return@MBottomSheet
        }
        if (state.historyOpen) {
            History(state, milli)
            return@MBottomSheet
        }
        if (state.creditsOpen) {
            Credits(state, milli, onPlus)
            return@MBottomSheet
        }
        Header(state, milli)
        Spacer(Modifier.height(10.dp))
        if (state.messages.isEmpty() && !state.sending) {
            Bubble(state.greeting?.text ?: tr("Привет! Какую сборку соберём?"), mine = false)
            Spacer(Modifier.height(10.dp))
            val chips = state.greeting?.chips.orEmpty()
            val suggestions = state.greeting?.suggestions.orEmpty().ifEmpty { EXAMPLES }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { chip ->
                    MChip(chip.label, selected = false, onClick = {
                        val session = chip.sessionId
                        if (session != null) milli.openSession(session) else milli.send(chip.text ?: chip.label)
                    })
                }
                suggestions.forEach { text -> MChip(text, selected = false, onClick = { milli.setDraft(text) }) }
            }
        }
        val last = state.messages.lastOrNull()
        state.messages.forEach { message ->
            Spacer(Modifier.height(8.dp))
            MessageView(message, active = message === last && !state.sending, state = state, milli = milli, job = job)
        }
        if (state.sending) {
            Spacer(Modifier.height(10.dp))
            MBusyCard(label = tr("Милли думает"), progress = null, note = state.stage?.let(::trText))
        }
        val error = state.error ?: state.out
        if (error != null) {
            Spacer(Modifier.height(10.dp))
            ErrorCard(error.kind, error.text, retry = error.retry && state.failedText != null, state = state, milli = milli, onPlus = onPlus, onSignIn = onSignIn)
        }
        state.shareCode?.let { code ->
            Spacer(Modifier.height(10.dp))
            Text(tr("Код для друзей") + ": " + code, style = MillidaType.small, color = colors.fgMuted)
        }
        Spacer(Modifier.height(12.dp))
        Composer(state, milli)
    }
}

@Composable
private fun Header(state: MilliState, milli: MilliModel) {
    val colors = millida
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.left?.let { left ->
            MBadge(tr("осталось {n}", left), if (left > 0) colors.accentText else colors.warning, colors.accentSoft)
        }
        Spacer(Modifier.weight(1f))
        MTextButton(tr("История"), onClick = milli::openHistory, icon = MIcons.clock)
        MTextButton(tr("Новый чат"), onClick = milli::newChat, enabled = state.messages.isNotEmpty() || state.sending)
    }
}

@Composable
private fun Composer(state: MilliState, milli: MilliModel) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MField(
            value = state.draft,
            onValueChange = milli::setDraft,
            placeholder = tr("Опиши сборку…"),
            modifier = Modifier.weight(1f),
            singleLine = false,
            maxLines = 4,
            imeAction = ImeAction.Send,
            onImeAction = { milli.send() },
            enabled = !state.sending,
        )
        if (state.sending) {
            MSecondaryButton(tr("Стоп"), onClick = { milli.stop() }, size = MButtonSize.Small)
        } else {
            MPrimaryButton(
                tr("Отправить"),
                onClick = { milli.send() },
                enabled = state.canSend && state.draft.isNotBlank(),
                icon = MIcons.send,
                size = MButtonSize.Small,
            )
        }
    }
    if (state.draft.length > MilliClient.TEXT_MAX - 100) {
        Text("${state.draft.length}/${MilliClient.TEXT_MAX}", style = MillidaType.small, color = millida.fgFaint)
    }
}

@Composable
private fun Bubble(text: String, mine: Boolean) {
    val colors = millida
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            text,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .pixelSurface(if (mine) colors.accentSoft else colors.surface2, MillidaCut.control)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            style = MillidaType.body,
            color = if (mine) colors.accentText else colors.fg,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageView(message: MilliMessage, active: Boolean, state: MilliState, milli: MilliModel, job: ModpackJob?) {
    if (message.text.isNotBlank()) Bubble(message.text, message.mine)
    if (message.mine) return
    if (message.asksSize && active) {
        Spacer(Modifier.height(8.dp))
        SizePick(onPick = milli::pickSize)
    }
    val plan = message.plan
    if (plan != null && message.pack == null) {
        Spacer(Modifier.height(8.dp))
        PlanCard(plan, active, milli)
    }
    val pack = message.pack
    if (pack != null) {
        Spacer(Modifier.height(8.dp))
        // The card shows the newest revision of this chat's pack; an older message keeps its own.
        val shown = if (state.head != null && (pack.buildId == state.head.buildId || pack.chain != null && pack.chain == state.head.chain)) state.head else pack
        if (shown.stub) {
            MSecondaryButton(tr("Открыть сборку"), onClick = { milli.openSession(state.sessionId ?: return@MSecondaryButton) }, size = MButtonSize.Small)
        } else {
            PackCard(shown, state, milli, job, editable = shown === state.head)
        }
    }
    val looks = message.looks
    if (looks != null && looks.items.isNotEmpty() && active) {
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            looks.items.forEach { item -> MChip(item.title, selected = false, onClick = { milli.send(tr("Возьми «{title}»", item.title)) }) }
        }
    }
    if (active && message.suggestions.isNotEmpty() && message.plan == null) {
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            message.suggestions.take(4).forEach { text -> MChip(text, selected = false, onClick = { milli.send(text) }) }
        }
    }
}

/** «Сколько модов взять?»: four sizes or a number of one's own (desktop MilliSizePick). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SizePick(onPick: (Int) -> Unit) {
    var own by rememberSaveable { mutableStateOf("") }
    val words = listOf(tr("лёгкая"), tr("обычная"), tr("большая"), tr("огромная"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Milli.SIZES.forEachIndexed { index, n -> MChip("≈$n · ${words[index]}", selected = false, onClick = { onPick(n) }) }
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MField(
            value = own,
            onValueChange = { own = it.filter(Char::isDigit).take(3) },
            placeholder = tr("Число модов"),
            modifier = Modifier.weight(1f),
            keyboardType = KeyboardType.Number,
            onImeAction = { own.toIntOrNull()?.let(onPick) },
        )
        MSecondaryButton(tr("Готово"), onClick = { own.toIntOrNull()?.let(onPick) }, enabled = own.toIntOrNull() != null, size = MButtonSize.Small)
    }
}

/** The plan before the build (desktop MilliPlan): title, themes, key mods, then «Принять / Ещё хочу / Поменяй». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanCard(plan: MilliPlanCard, active: Boolean, milli: MilliModel) {
    val colors = millida
    Column(
        Modifier.fillMaxWidth().pixelSurface(colors.surface2, MillidaCut.plate).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(plan.title, style = MillidaType.rowTitle.copy(fontWeight = FontWeight.Black), color = colors.fg)
        val version = listOfNotNull(plan.mc ?: plan.mcPick, (plan.loader ?: plan.loaderPick)?.let { Milli.LOADER_LABEL[it] ?: it }).joinToString(" · ")
        val size = plan.counts?.mods?.takeIf { it > 0 } ?: plan.size
        Text(listOf(version, if (size > 0) tr("≈{n} модов", size) else "").filter { it.isNotBlank() }.joinToString(" · "), style = MillidaType.small, color = colors.fgMuted)
        if (plan.themes.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                plan.themes.forEach { MBadge(it, colors.fgMuted, colors.inset) }
            }
        }
        if (plan.mods.isNotEmpty()) Text(plan.mods.joinToString(", ") { it.title }, style = MillidaType.small, color = colors.fgSubtle)
        if (plan.avoid.isNotEmpty()) Text(tr("Без: {0}", plan.avoid.joinToString(", ")), style = MillidaType.small, color = colors.fgFaint)
        if (active) {
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MPrimaryButton(tr("Принять"), onClick = milli::acceptPlan, icon = MIcons.check, size = MButtonSize.Small)
                MSecondaryButton(tr("Ещё хочу"), onClick = { milli.setDraft(tr("Ещё хочу:") + " ") }, size = MButtonSize.Small)
                MSecondaryButton(tr("Поменяй"), onClick = { milli.setDraft(tr("Поменяй:") + " ") }, size = MButtonSize.Small)
            }
        }
    }
}

/** The pack (desktop MilliPack): version, loader and check, the projects to tick, «Установить». */
@Composable
private fun PackCard(pack: MilliPack, state: MilliState, milli: MilliModel, job: ModpackJob?, editable: Boolean) {
    val colors = millida
    var name by remember(pack.buildId) { mutableStateOf(pack.title.take(24)) }
    Column(
        Modifier.fillMaxWidth().pixelSurface(colors.surface2, MillidaCut.plate).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(pack.title, style = MillidaType.rowTitle.copy(fontWeight = FontWeight.Black), color = colors.fg)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            MBadge(pack.mcVersion, colors.fgMuted, colors.inset)
            MBadge(Milli.LOADER_LABEL[pack.loader] ?: pack.loader, colors.fgMuted, colors.inset)
            when (pack.verified) {
                true -> MBadge(tr("проверено"), colors.accentText, colors.accentSoft)
                false -> MBadge(tr("Упала при проверке"), colors.danger, colors.inset)
                null -> Unit
            }
        }
        if (pack.notes.isNotBlank()) Text(pack.notes, style = MillidaType.small, color = colors.fgMuted)
        val excluded = Milli.excludedLines(pack)
        if (excluded.isNotEmpty()) Text(tr("Не вошли: {0}", excluded.joinToString("; ")), style = MillidaType.small, color = colors.fgFaint)
        val block = remember(pack.buildId) { milli.phoneBlock(pack) }
        if (block != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MIcon(MIcons.alert, size = 16.dp, color = colors.warning)
                Spacer(Modifier.width(6.dp))
                Text(block, style = MillidaType.small, color = colors.warning)
            }
        }
        val rows = pack.mods.map { Triple(it, "mods", if (it.base) tr("база") else null) } +
            pack.resourcepacks.map { Triple(it, "resourcepacks", tr("ресурспак")) } +
            pack.shaders.map { Triple(it, "shaders", tr("шейдер")) }
        rows.forEachIndexed { index, (item, tab, tag) ->
            if (index > 0) MDivider()
            ItemRow(item, tag, checked = item.slug in AiBuilder.LOCKED_SLUGS || item.projectId !in state.off, locked = !editable || item.slug in AiBuilder.LOCKED_SLUGS) {
                milli.toggle(item, tab)
            }
        }
        if (!editable) return@Column
        if (job != null) {
            MBusyCard(label = tr("Ставим «{title}»", job.title), progress = job.progress, note = job.stage)
            return@Column
        }
        val chosen = Milli.chosen(pack, state.off)
        val count = chosen.mods.size + chosen.resourcepacks.size + chosen.shaders.size
        MField(value = name, onValueChange = { name = it.take(24) }, placeholder = tr("Название сборки"), leadingIcon = MIcons.edit)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MPrimaryButton(
                tr("Установить"),
                onClick = { milli.install(pack, name) },
                modifier = Modifier.weight(1f),
                enabled = count > 0 && block == null && !state.benchBusy,
                icon = MIcons.download,
            )
            MSecondaryButton(tr("Отменить"), onClick = milli::undo, enabled = !state.benchBusy, size = MButtonSize.Small)
        }
        Text(tr("{chosenCount} из {size}", count, pack.total), style = MillidaType.small, color = colors.fgFaint)
    }
}

@Composable
private fun ItemRow(item: MilliItem, tag: String?, checked: Boolean, locked: Boolean, onToggle: () -> Unit) {
    val note = item.riskNote?.takeIf { item.risk == "risky" && it.isNotBlank() }
    MListRow(
        title = if (tag != null) "${item.title} · $tag" else item.title,
        subtitle = note ?: item.why.ifBlank { item.descriptionRu ?: item.description }?.ifBlank { null },
        plate = false,
        leading = { MRemoteImage(url = item.icon, icon = MIcons.box, size = 36.dp) },
        trailing = { MToggle(checked = checked, onChange = { onToggle() }, enabled = !locked) },
    )
}

@Composable
private fun ErrorCard(
    kind: MilliErrorKind,
    text: String,
    retry: Boolean,
    state: MilliState,
    milli: MilliModel,
    onPlus: () -> Unit,
    onSignIn: () -> Unit,
) {
    val colors = millida
    Column(
        Modifier.fillMaxWidth().pixelSurface(colors.surface2, MillidaCut.plate).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MIcon(MIcons.alert, size = 18.dp, color = if (kind == MilliErrorKind.LIMIT) colors.warning else colors.danger)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MillidaType.rowTitle, color = colors.fg, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (kind) {
                MilliErrorKind.LIMIT -> {
                    if (state.status?.plus != true) MPrimaryButton(tr("Больше с PLUS"), onClick = onPlus, icon = MIcons.crown, size = MButtonSize.Small)
                    MSecondaryButton(tr("Докупить запросы"), onClick = milli::openCredits, icon = MIcons.ruby, size = MButtonSize.Small)
                }
                MilliErrorKind.PLUS -> MPrimaryButton(tr("Оформить PLUS"), onClick = onPlus, icon = MIcons.crown, size = MButtonSize.Small)
                MilliErrorKind.AUTH -> MPrimaryButton(tr("Войти"), onClick = onSignIn, size = MButtonSize.Small)
                else -> if (retry) MSecondaryButton(tr("Повторить"), onClick = milli::retry, size = MButtonSize.Small)
            }
        }
    }
}

@Composable
private fun History(state: MilliState, milli: MilliModel) {
    MTextButton(tr("Назад"), onClick = milli::closeHistory)
    Spacer(Modifier.height(8.dp))
    val list = state.sessions
    when {
        list == null -> MBusyCard(label = tr("Загружаем"), progress = null)
        list.isEmpty() -> Text(tr("Чатов пока нет"), style = MillidaType.body, color = millida.fgMuted)
        else -> list.forEachIndexed { index, head ->
            if (index > 0) MDivider()
            MListRow(title = head.title.ifBlank { tr("Без названия") }, plate = false, icon = MIcons.sparkle, onClick = { milli.openSession(head.id) })
        }
    }
}

/** More requests for rubies (desktop MilliCredits): spent only after the day and the month run out. */
@Composable
private fun Credits(state: MilliState, milli: MilliModel, onPlus: () -> Unit) {
    val colors = millida
    MTextButton(tr("Назад"), onClick = milli::closeCredits)
    Spacer(Modifier.height(8.dp))
    val offer = state.credits
    if (offer == null) {
        MBusyCard(label = tr("Загружаем"), progress = null)
        return
    }
    Text(tr("Запасные запросы тратятся, когда кончится лимит дня и месяца"), style = MillidaType.small, color = colors.fgMuted)
    Spacer(Modifier.height(8.dp))
    offer.packs.forEach { pack ->
        MListRow(
            title = "+" + tr("{n} запросов", pack.requests),
            plate = false,
            icon = MIcons.sparkle,
            trailing = {
                MPrimaryButton("◆" + pack.rubies, onClick = { milli.buyCredits(pack.code) }, enabled = !state.buying && offer.rubies >= pack.rubies, size = MButtonSize.Small)
            },
        )
    }
    Spacer(Modifier.height(8.dp))
    if (state.status?.plus != true) MSecondaryButton(tr("Больше с PLUS"), onClick = onPlus, icon = MIcons.crown, modifier = Modifier.fillMaxWidth())
}
