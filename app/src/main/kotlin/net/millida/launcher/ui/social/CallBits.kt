package net.millida.launcher.ui.social

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.millida.launcher.LauncherViewModel
import net.millida.launcher.UiState
import net.millida.launcher.call.CallCenter
import net.millida.launcher.call.CallUiState
import net.millida.launcher.call.RoomInvite
import net.millida.launcher.core.call.CallMode
import net.millida.launcher.core.call.CallRules
import net.millida.launcher.core.call.CallStatus
import net.millida.launcher.core.friends.DialogKind
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.ui.MAvatar
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MDangerButton
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIconButton
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MTextButton
import net.millida.launcher.ui.MillidaCut
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.millida
import net.millida.launcher.ui.pixelSurface
import net.millida.launcher.ui.plateFrame

/**
 * Calls inside the launcher: the incoming card, the bar of a call in progress
 * and the invitation into a group conversation. Receiving runs while the
 * launcher is on screen; behind the game the friends bridge holds it.
 */
@Composable
internal fun CallLayer(state: UiState, model: LauncherViewModel) {
    val context = LocalContext.current
    val center = remember { CallCenter.get(context) }
    val call by center.state.collectAsStateWithLifecycle()
    val invite by center.roomInvite.collectAsStateWithLifecycle()

    LaunchedEffect(state.friends, state.dialogs) {
        val fromDialogs = state.dialogs.filter { it.kind == DialogKind.DM && it.title.isNotEmpty() }.associate { it.id to it.title }
        val fromFriends = state.friends.associate { it.userId to it.shownName() }
        center.nicknames = fromDialogs + fromFriends
    }
    LaunchedEffect(center) {
        center.notices.collect { model.notice(it.text, isError = it.error) }
    }
    if (state.millidaSignedIn) {
        LifecycleResumeEffect(center) {
            val release = center.retainPump()
            onPauseOrDispose { release() }
        }
    }

    val accept = rememberMicGate(model) { center.accept() }
    // The voice panel folds into a small pill in the corner and stays folded until opened again.
    var collapsed by rememberSaveable { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        when (call.status) {
            CallStatus.IDLE -> invite?.let { room ->
                RoomInviteCard(
                    invite = room,
                    onJoin = rememberMicGate(model) { center.joinRoom(room.roomId, room.title) },
                    onDismiss = center::dismissRoomInvite,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
            CallStatus.INCOMING -> IncomingCallCard(
                call = call,
                onAccept = accept,
                onDecline = center::decline,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            else -> if (collapsed) {
                VoicePill(call = call, center = center, onExpand = { collapsed = false }, modifier = Modifier.align(Alignment.TopEnd))
            } else {
                CallBar(call = call, center = center, onCollapse = { collapsed = true }, modifier = Modifier.align(Alignment.TopCenter))
            }
        }
    }
}

/** Runs [action] once the microphone is allowed, asking for it first when needed. */
@Composable
internal fun rememberMicGate(model: LauncherViewModel, action: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val center = remember { CallCenter.get(context) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val next = pending
        pending = null
        if (granted) {
            next?.invoke()
        } else {
            model.notice(tr("Без микрофона разговор не начать — разреши его в настройках телефона"), isError = true)
        }
    }
    return {
        if (center.micGranted()) {
            action()
        } else {
            pending = action
            ask.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}

@Composable
private fun IncomingCallCard(call: CallUiState, onAccept: () -> Unit, onDecline: () -> Unit, modifier: Modifier = Modifier) {
    val colors = millida
    Column(
        modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .pixelSurface(colors.raised, MillidaCut.plate, colors.plateFrame())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MAvatar(url = avatarFor(call.peerNick), size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(call.title, style = MillidaType.rowTitle, color = colors.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tr("Входящий звонок"), style = MillidaType.small, color = colors.fgSubtle)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MPrimaryButton(tr("Ответить"), onClick = onAccept, modifier = Modifier.weight(1f), icon = MIcons.phone)
            MDangerButton(tr("Отклонить"), onClick = onDecline, modifier = Modifier.weight(1f), icon = MIcons.phoneHang, size = MButtonSize.Medium)
        }
    }
}

@Composable
private fun RoomInviteCard(invite: RoomInvite, onJoin: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val colors = millida
    Row(
        modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .pixelSurface(colors.raised, MillidaCut.plate, colors.plateFrame())
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoomAvatar(size = 40.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            tr("{nick} зовёт в «{title}»", invite.nick, invite.title),
            modifier = Modifier.weight(1f),
            style = MillidaType.small.copy(fontWeight = FontWeight.Bold),
            color = colors.fg,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        MTextButton(tr("Зайти"), onClick = onJoin, icon = MIcons.headset)
        MIconButton(MIcons.close, onClick = onDismiss, label = tr("Скрыть"))
    }
}

@Composable
private fun CallBar(call: CallUiState, center: CallCenter, onCollapse: () -> Unit, modifier: Modifier = Modifier) {
    val colors = millida
    val line = callStateLine(call)
    Column(
        modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .pixelSurface(colors.raised, MillidaCut.plate, colors.plateFrame())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (call.mode == CallMode.ROOM) RoomAvatar(size = 36.dp) else MAvatar(url = avatarFor(call.peerNick), size = 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(call.title, style = MillidaType.rowTitle, color = colors.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, style = MillidaType.small, color = colors.fgSubtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            MIconButton(MIcons.chevronUp, onClick = onCollapse, label = tr("Свернуть"))
        }
        if (call.mode == CallMode.ROOM && call.status == CallStatus.ACTIVE) VoicePeople(call)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MIconButton(
                if (call.muted) MIcons.micOff else MIcons.mic,
                onClick = center::toggleMute,
                tint = if (call.muted) colors.danger else colors.fgSubtle,
                label = if (call.muted) tr("Включить микрофон") else tr("Выключить микрофон"),
            )
            MIconButton(
                if (call.deafened) MIcons.headsetOff else MIcons.headset,
                onClick = center::toggleDeafen,
                tint = if (call.deafened) colors.danger else colors.fgSubtle,
                label = if (call.deafened) tr("Включить звук") else tr("Заглушить звук"),
            )
            MIconButton(
                if (call.speaker) MIcons.volume else MIcons.mute,
                onClick = center::toggleSpeaker,
                tint = if (call.speaker) colors.accentText else colors.fgSubtle,
                label = if (call.speaker) tr("Выключить громкую связь") else tr("Громкая связь"),
            )
            if (call.mode == CallMode.ROOM && !call.party) {
                MIconButton(MIcons.bell, onClick = { center.ringRoom(call.roomId) }, label = tr("Позвать остальных"))
            }
            Spacer(Modifier.weight(1f))
            MDangerButton(
                if (call.mode == CallMode.ROOM) tr("Выйти") else tr("Завершить"),
                onClick = center::hangUp,
                icon = MIcons.phoneHang,
                size = MButtonSize.Medium,
            )
        }
    }
}

@Composable
private fun callStateLine(call: CallUiState): String {
    val now by produceState(System.currentTimeMillis(), call.status, call.answeredAt) {
        while (call.status == CallStatus.ACTIVE) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val parts = buildList {
        if (call.status == CallStatus.ACTIVE && call.answeredAt > 0) add(CallRules.formatTime(now - call.answeredAt))
        if (call.mode == CallMode.ROOM && call.status == CallStatus.ACTIVE) add(tr("{0} в разговоре", call.parts.size + 1))
        add(
            when (call.status) {
                CallStatus.OUTGOING -> tr("Звоним…")
                CallStatus.CONNECTING -> tr("Соединяем…")
                else -> call.quality.text
            },
        )
        if (call.peerMuted) add(tr("без микрофона"))
    }
    return parts.joinToString(" · ")
}

/** Everyone in the conversation, the player first: a crossed microphone for whoever is muted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoicePeople(call: CallUiState) {
    val colors = millida
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        VoiceChip(tr("Ты"), muted = call.muted, deafened = call.deafened)
        call.parts.forEach { part -> VoiceChip(part.nick, muted = part.muted, deafened = part.deafened) }
        if (call.parts.isEmpty()) Text(tr("Пока никого — позови друзей"), style = MillidaType.small, color = colors.fgFaint)
    }
}

@Composable
private fun VoiceChip(nick: String, muted: Boolean, deafened: Boolean) {
    val colors = millida
    Row(
        Modifier
            .pixelSurface(colors.surface2, MillidaCut.badge)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MIcon(
            when {
                deafened -> MIcons.headsetOff
                muted -> MIcons.micOff
                else -> MIcons.mic
            },
            size = 12.dp,
            color = if (muted || deafened) colors.danger else colors.accentText,
        )
        Text(nick, style = MillidaType.small, color = colors.fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
    }
}

/** The folded panel: the microphone at a glance and one tap to mute; the rest opens the full panel. */
@Composable
private fun VoicePill(call: CallUiState, center: CallCenter, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val colors = millida
    Row(
        modifier
            .pixelSurface(colors.raised, MillidaCut.plate, colors.plateFrame())
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MIconButton(
            if (call.muted) MIcons.micOff else MIcons.mic,
            onClick = center::toggleMute,
            tint = if (call.muted) colors.danger else colors.accentText,
            label = if (call.muted) tr("Включить микрофон") else tr("Выключить микрофон"),
        )
        Text(
            if (call.mode == CallMode.ROOM) tr("{0} в разговоре", call.parts.size + 1) else call.title,
            style = MillidaType.small.copy(fontWeight = FontWeight.Bold),
            color = colors.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 140.dp),
        )
        MIconButton(MIcons.chevronDown, onClick = onExpand, label = tr("Развернуть"))
    }
}
