package net.millida.launcher.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.millida.launcher.core.LowMemoryNotice

import net.millida.launcher.core.i18n.tr
/** Shown on start while the player has not asked to stop seeing it. */
@Composable
fun LowMemoryNoticeDialog(notice: LowMemoryNotice, onClose: (hideForever: Boolean) -> Unit) {
    var hide by rememberSaveable { mutableStateOf(false) }
    MDialog(
        title = tr("Мало памяти"),
        onDismiss = { onClose(hide) },
        body = {
            Text(notice.text, style = MillidaType.body, color = millida.fgMuted)
            Spacer(Modifier.height(8.dp))
            MSwitchRow(title = tr("Не показывать снова"), hint = null, checked = hide, onChange = { hide = it })
        },
        actions = {
            MPrimaryButton(tr("Понятно"), onClick = { onClose(hide) })
        },
    )
}

/** Asked before every start on such a phone: the player decides, the launcher only warns. */
@Composable
fun LowMemoryPlayDialog(notice: LowMemoryNotice, onPlay: () -> Unit, onCancel: () -> Unit) {
    MConfirmDialog(
        title = tr("Мало памяти"),
        text = notice.text,
        confirm = tr("Всё равно играть"),
        onConfirm = onPlay,
        onDismiss = onCancel,
        danger = false,
    )
}

/** One line before a big pack starts on a weak phone; the answer is kept, the switch lives in the settings. */
@Composable
fun LiteModeOfferDialog(onEnable: () -> Unit, onKeep: () -> Unit, onCancel: () -> Unit) {
    MDialog(
        title = tr("Мало памяти"),
        onDismiss = onCancel,
        body = {
            Text(tr("Для этого телефона мало памяти: включить лёгкий режим?"), style = MillidaType.body, color = millida.fgMuted)
        },
        actions = {
            MPrimaryButton(tr("Включить"), onClick = onEnable)
            MPrimaryButton(tr("Играть как есть"), onClick = onKeep)
        },
    )
}
