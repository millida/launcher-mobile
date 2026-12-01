package net.millida.launcher.ui.social

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.millida.launcher.LauncherViewModel
import net.millida.launcher.call.CallCenter
import net.millida.launcher.core.call.CallMode
import net.millida.launcher.core.call.CallStatus
import net.millida.launcher.core.friends.Friend
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.party.Party
import net.millida.launcher.core.party.PartyChat
import net.millida.launcher.core.party.PartyCodes
import net.millida.launcher.core.party.PartyMember
import net.millida.launcher.core.party.PartyRoom
import net.millida.launcher.core.party.PartyTarget
import net.millida.launcher.ui.MBottomSheet
import net.millida.launcher.ui.MBusyCard
import net.millida.launcher.ui.MButtonRow
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MCard
import net.millida.launcher.ui.MChip
import net.millida.launcher.ui.MErrorCard
import net.millida.launcher.ui.MField
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIconButton
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MSecondaryButton
import net.millida.launcher.ui.MTextButton
import net.millida.launcher.ui.MillidaCut
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.millida
import net.millida.launcher.ui.pixelSurface

private const val CHAT_LINES = 6

/**
 * The party on the friends screen (desktop PartyPanel): members with «Готов»
 * and who talks, the party's voice, its chat, open rooms and the code.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PartyCard(model: LauncherViewModel, friends: List<Friend>, modifier: Modifier = Modifier) {
    val colors = millida
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val center = remember { CallCenter.get(context) }
    val call by center.state.collectAsStateWithLifecycle()
    val partyState by model.party.state.collectAsStateWithLifecycle()
    val party = partyState.party
    val me = partyState.me
    var rooms by rememberSaveable { mutableStateOf(false) }
    var memberMenu by remember { mutableStateOf<PartyMember?>(null) }
    val joinVoice = rememberMicGate(model) { party?.let { center.joinParty(it.id) } }

    MCard(modifier = modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Пати"), style = MillidaType.rowTitle.copy(fontWeight = FontWeight.Black), color = colors.fg, modifier = Modifier.weight(1f))
            if (party != null) Text(tr("пати {n}/{max}", party.members.size, party.capacity.takeIf { it > 0 } ?: party.members.size), style = MillidaType.small, color = colors.fgSubtle)
        }
        partyState.invites.forEach { invite ->
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("{nick} зовёт в пати", invite.from.nickname), style = MillidaType.small, color = colors.fg, modifier = Modifier.weight(1f))
                MPrimaryButton(tr("Вступить"), onClick = { model.party.accept(invite) }, size = MButtonSize.Small)
                Spacer(Modifier.width(6.dp))
                MTextButton(tr("Отклонить"), onClick = { model.party.decline(invite) })
            }
        }
        Spacer(Modifier.height(8.dp))
        if (party == null) {
            MButtonRow {
                MPrimaryButton(tr("Собрать пати"), onClick = model.party::create, icon = MIcons.users, size = MButtonSize.Small, loading = partyState.busy)
                MSecondaryButton(tr("Найти пати"), onClick = { rooms = true }, icon = MIcons.search, size = MButtonSize.Small)
                MSecondaryButton(tr("Код пати"), onClick = model.party::showCode, size = MButtonSize.Small)
            }
        } else {
            val leader = party.leader(me)
            party.members.forEach { member ->
                MemberRow(
                    member = member,
                    party = party,
                    me = me,
                    onClick = if (leader && member.userId != me) ({ memberMenu = member }) else null,
                )
            }
            if (leader && party.withOthers) {
                Spacer(Modifier.height(4.dp))
                Text(tr("Зайди на сервер — пати получит приглашение зайти следом"), style = MillidaType.small, color = colors.fgSubtle)
            }
            Spacer(Modifier.height(8.dp))
            val mine = party.members.firstOrNull { it.userId == me }
            val inVoice = call.mode == CallMode.ROOM && call.party && call.roomId == party.id && call.status != CallStatus.IDLE
            MButtonRow {
                if (mine != null) {
                    if (mine.ready) {
                        MSecondaryButton(tr("Не готов"), onClick = { model.party.setReady(false) }, size = MButtonSize.Small, icon = MIcons.check)
                    } else {
                        MPrimaryButton(tr("Готов"), onClick = { model.party.setReady(true) }, size = MButtonSize.Small, icon = MIcons.check)
                    }
                }
                if (inVoice) {
                    MSecondaryButton(tr("Выйти из голоса"), onClick = center::leaveRoom, size = MButtonSize.Small, icon = MIcons.phoneHang)
                } else {
                    MSecondaryButton(tr("Голос пати"), onClick = joinVoice, size = MButtonSize.Small, icon = MIcons.headset)
                }
            }
            Spacer(Modifier.height(6.dp))
            MButtonRow {
                MSecondaryButton(tr("Код пати"), onClick = model.party::showCode, size = MButtonSize.Small)
                if (leader && party.room?.open == true) {
                    MSecondaryButton(tr("Закрыть комнату"), onClick = model.party::closeRoom, size = MButtonSize.Small)
                } else {
                    MSecondaryButton(tr("Найти пати"), onClick = { rooms = true }, size = MButtonSize.Small, icon = MIcons.search)
                }
                MTextButton(tr("Выйти из пати"), onClick = model.party::leave)
            }
            party.chat?.let { lines -> PartyChatBlock(lines, onSend = model.party::sendChat) }
            val online = friends.filter { it.online && party.members.none { member -> member.userId == it.userId } }.take(4)
            if (online.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                online.forEach { friend ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(friend.nickname, style = MillidaType.small, color = colors.fg, modifier = Modifier.weight(1f))
                        MTextButton(tr("Позвать в пати"), onClick = { model.party.invite(friend.userId, friend.nickname) })
                    }
                }
            }
        }
        partyState.code?.let { code ->
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(PartyCodes.pretty(code.code), style = MillidaType.pixelLarge, color = colors.fg, modifier = Modifier.weight(1f))
                MSecondaryButton(tr("Скопировать"), onClick = {
                    clipboard.setText(AnnotatedString(code.url.ifBlank { "millida://party/" + code.code }))
                    model.notice(tr("Ссылка скопирована — отправь другу"))
                }, icon = MIcons.copy, size = MButtonSize.Small)
            }
        }
    }

    memberMenu?.let { member ->
        MBottomSheet(onDismiss = { memberMenu = null }, title = member.nickname) {
            MButtonRow {
                MSecondaryButton(tr("Сделать лидером"), onClick = {
                    memberMenu = null
                    model.party.promote(member.userId)
                }, icon = MIcons.crown, size = MButtonSize.Small)
                MSecondaryButton(tr("Исключить"), onClick = {
                    memberMenu = null
                    model.party.kick(member.userId)
                }, icon = MIcons.ban, size = MButtonSize.Small)
            }
        }
    }
    if (rooms) PartyRoomsSheet(model, onDismiss = { rooms = false })
}

/** One member: the leader's crown, «Готов», and a microphone while they talk in the party's voice. */
@Composable
private fun MemberRow(member: PartyMember, party: Party, me: String, onClick: (() -> Unit)?) {
    val colors = millida
    val voice = party.voice.firstOrNull { it.userId == member.userId }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (member.userId == party.leaderId) MIcon(MIcons.crown, size = 14.dp, color = colors.accentText)
        Text(
            member.nickname + if (member.userId == me) " · " + tr("Ты") else "",
            style = MillidaType.small.copy(fontWeight = FontWeight.Bold),
            color = colors.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (voice != null) MIcon(if (voice.muted) MIcons.micOff else MIcons.mic, size = 14.dp, color = if (voice.muted) colors.danger else colors.accentText)
        Text(
            if (member.ready) tr("Готов") else tr("Не готов"),
            style = MillidaType.tabLabel.copy(fontWeight = FontWeight.Bold),
            color = if (member.ready) colors.accentText else colors.fgFaint,
        )
    }
}

/** The party chat: the newest lines and a field; the service's own lines are quieter. */
@Composable
private fun PartyChatBlock(lines: List<net.millida.launcher.core.party.PartyChatLine>, onSend: (String) -> Unit) {
    val colors = millida
    var draft by rememberSaveable { mutableStateOf("") }
    val send = {
        if (draft.isNotBlank()) {
            onSend(draft)
            draft = ""
        }
    }
    Spacer(Modifier.height(10.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .pixelSurface(colors.surface2, MillidaCut.control)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val recent = PartyChat.recent(lines, CHAT_LINES)
        if (recent.isEmpty()) Text(tr("Напиши пати, куда идём"), style = MillidaType.small, color = colors.fgFaint)
        recent.forEach { line ->
            if (line.system) {
                Text(line.text, style = MillidaType.small, color = colors.fgFaint)
            } else {
                Text(line.nickname + ": " + line.text, style = MillidaType.small, color = colors.fg)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        MField(
            value = draft,
            onValueChange = { draft = it.take(PartyChat.MAX_TEXT) },
            placeholder = tr("Сообщение"),
            imeAction = ImeAction.Send,
            onImeAction = send,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(6.dp))
        MIconButton(MIcons.send, onClick = send, label = tr("Отправить"), enabled = draft.isNotBlank())
    }
}

/**
 * «Найти пати» (desktop PartyRoomsMenu): open rooms of the player's age group,
 * one tap to walk in, or a room of one's own for a server or a game version.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartyRoomsSheet(model: LauncherViewModel, onDismiss: () -> Unit) {
    val colors = millida
    val partyState by model.party.state.collectAsStateWithLifecycle()
    val ui by model.ui.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf("rooms") }
    LaunchedEffect(partyState.age) { if (partyState.age != null) model.party.loadRooms() }
    MBottomSheet(onDismiss = onDismiss, title = tr("Найти пати")) {
        if (partyState.age == null) {
            Text(tr("Возраст"), style = MillidaType.rowTitle, color = colors.fg)
            Text(tr("Комнаты подбираются по возрасту — укажи свой один раз"), style = MillidaType.small, color = colors.fgSubtle)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("u13" to tr("До 13"), "13_15" to "13–15", "16_17" to "16–17", "adult" to "18+").forEach { (id, label) ->
                    MChip(label, selected = false, onClick = { model.party.setAge(id) })
                }
            }
            return@MBottomSheet
        }
        MButtonRow {
            MChip(tr("Открытые комнаты"), selected = tab == "rooms", onClick = { tab = "rooms" })
            MChip(tr("Своя комната"), selected = tab == "own", onClick = { tab = "own" })
        }
        Spacer(Modifier.height(10.dp))
        if (tab == "rooms") {
            val list = partyState.rooms
            when {
                partyState.roomsError != null -> MErrorCard(partyState.roomsError.orEmpty(), onRetry = model.party::loadRooms)
                list == null -> MBusyCard(label = tr("Загружаем"), progress = null)
                list.isEmpty() -> {
                    Text(tr("Сейчас никто не ждёт"), style = MillidaType.body, color = colors.fgMuted)
                    Spacer(Modifier.height(6.dp))
                    MSecondaryButton(tr("Открыть свою"), onClick = { tab = "own" }, size = MButtonSize.Small)
                }
                else -> list.forEach { room -> RoomRow(room, busy = partyState.busy, onJoin = { model.party.joinRoom(room) }) }
            }
        } else {
            OwnRoom(versions = ui.profiles.map { it.gameVersion }.filter { it.isNotBlank() }.distinct().take(8), busy = partyState.busy) { target ->
                model.party.openRoom(target)
                onDismiss()
            }
        }
    }
}

@Composable
private fun RoomRow(room: PartyRoom, busy: Boolean, onJoin: () -> Unit) {
    val colors = millida
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        MIcon(if (room.target.kind == "server") MIcons.server else MIcons.blocks, size = 18.dp, color = colors.fgSubtle)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(room.target.title.ifBlank { room.target.ref }, style = MillidaType.rowTitle, color = colors.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                room.host.nickname.ifBlank { tr("Игрок") } + " · " + tr("В комнате {n} из {max}", room.size, room.capacity),
                style = MillidaType.small,
                color = colors.fgSubtle,
                maxLines = 1,
            )
        }
        MPrimaryButton(tr("Зайти"), onClick = onJoin, size = MButtonSize.Small, enabled = !busy && room.size < room.capacity)
    }
}

/** A room of one's own: a server by its address, or a plain game version from the player's builds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OwnRoom(versions: List<String>, busy: Boolean, onOpen: (PartyTarget) -> Unit) {
    val colors = millida
    var address by rememberSaveable { mutableStateOf("") }
    Text(tr("Куда идём"), style = MillidaType.rowTitle, color = colors.fg)
    Spacer(Modifier.height(6.dp))
    Text(tr("Сервер"), style = MillidaType.small.copy(fontWeight = FontWeight.Bold), color = colors.fgSubtle)
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        MField(value = address, onValueChange = { address = it.trim().take(80) }, placeholder = tr("Адрес сервера"), modifier = Modifier.weight(1f))
        Spacer(Modifier.width(6.dp))
        MPrimaryButton(tr("Открыть комнату"), onClick = {
            onOpen(PartyTarget(kind = "server", ref = address, version = "", title = address, game = ""))
        }, enabled = !busy && address.contains('.'), size = MButtonSize.Small)
    }
    if (versions.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Text(tr("Чистая игра"), style = MillidaType.small.copy(fontWeight = FontWeight.Bold), color = colors.fgSubtle)
        Spacer(Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            versions.forEach { version ->
                MChip("Minecraft $version", selected = false, onClick = {
                    if (!busy) onOpen(PartyTarget(kind = "version", ref = version, version = version, title = "Minecraft $version", game = version))
                })
            }
        }
    }
}
