package net.millida.launcher.ui.shop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.rubies.PROMO_MAX
import net.millida.launcher.core.rubies.PackPromo
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MField
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIconButton
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MSecondaryButton
import net.millida.launcher.ui.MTextButton
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.millida

/**
 * «Есть промокод?» under a ruby pack (desktop `PackPromo.tsx`): the service
 * prices the pack with the code, the main button shows that price, and the
 * purchase sends the code.
 */
@Composable
internal fun PackPromoField(
    applied: PackPromo?,
    checking: Boolean,
    error: String?,
    onApply: (String) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = millida
    var open by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            applied != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MIcon(MIcons.check, size = 16.dp, color = colors.success)
                Text("${applied.code} · −${applied.percent}%", style = MillidaType.rowTitle, color = colors.fg)
                MIconButton(MIcons.close, onClick = onRemove, label = tr("Убрать промокод"))
            }
            !open && !checking -> MTextButton(tr("Есть промокод?"), onClick = { open = true })
            else -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MField(
                        value = code,
                        onValueChange = {
                            code = it.uppercase().take(PROMO_MAX)
                            if (error != null) onEdit()
                        },
                        placeholder = tr("Промокод"),
                        modifier = Modifier.weight(1f),
                        onImeAction = { if (code.isNotBlank() && !checking) onApply(code) },
                        autoCorrectEnabled = false,
                    )
                    MSecondaryButton(
                        if (checking) tr("Проверяем…") else tr("Применить"),
                        onClick = { onApply(code) },
                        enabled = code.isNotBlank() && !checking,
                        size = MButtonSize.Small,
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(error, style = MillidaType.small, color = colors.danger, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
