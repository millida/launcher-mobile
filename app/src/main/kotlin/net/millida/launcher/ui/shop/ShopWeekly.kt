package net.millida.launcher.ui.shop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.rubies.RubyItem
import net.millida.launcher.core.rubies.WeeklyParcel
import net.millida.launcher.core.rubies.WeeklyPath
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MCard
import net.millida.launcher.ui.MConfirmDialog
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MProgressBar
import net.millida.launcher.ui.MSecHead
import net.millida.launcher.ui.MSecondaryButton
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.Rarity
import net.millida.launcher.ui.groupDigits
import net.millida.launcher.ui.millida

internal class WeeklyActs(
    val busy: Boolean,
    val onStep: (Int) -> Unit,
    val onBoost: (WeeklyPath) -> Unit,
    val onGold: (RubyItem) -> Unit,
    val onParcel: (RubyItem) -> Unit,
)

/**
 * The week's path of stars (desktop Earn.tsx WeeklyPathBlock); in December it
 * is «Мастерская Деда Мороза». Tasks give stars, steps give shards, the full
 * path gives the week's item, the last stretch can be bought.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeeklyPathCard(path: WeeklyPath, acts: WeeklyActs, modifier: Modifier = Modifier) {
    val colors = millida
    var gold by remember { mutableStateOf<RubyItem?>(null) }
    var boostAsk by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MSecHead(if (path.theme == "workshop") tr("Мастерская Деда Мороза") else tr("Задания недели"), aside = {
            if (path.resetsAt.isNotBlank()) {
                Text(tr("Новые через"), style = MillidaType.small, color = colors.fgSubtle)
                Spacer(Modifier.width(4.dp))
                SecClock(path.resetsAt) {}
            }
        })
        MCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
            val choices = path.gold?.choices.orEmpty()
            if (choices.isNotEmpty()) {
                Text(tr("Все вещи Мастерской собраны: золотая расцветка одной из них"), style = MillidaType.small.copy(fontWeight = FontWeight.Bold), color = Rarity.LEGENDARY.color)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.forEach { item -> MSecondaryButton(item.name, onClick = { gold = item }, size = MButtonSize.Small, enabled = !acts.busy) }
                }
                Spacer(Modifier.height(10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ItemArt(path.prize, side = 56.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tr("Вещь недели"), style = MillidaType.tabLabel, color = colors.fgSubtle)
                    Text(path.prize.name, style = MillidaType.rowTitle.copy(fontWeight = FontWeight.Black), color = colors.fg, maxLines = 1)
                    if (path.prizePrice > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("в магазине"), style = MillidaType.tabLabel, color = colors.fgFaint)
                            Spacer(Modifier.width(4.dp))
                            Text("◆" + groupDigits(path.prizePrice), style = MillidaType.tabLabel.copy(textDecoration = TextDecoration.LineThrough), color = colors.fgFaint)
                        }
                    }
                    Text("${path.stars}/${path.need} ★ " + tr("— твоя"), style = MillidaType.small, color = colors.fgMuted)
                    MProgressBar(if (path.need > 0) (path.stars.toFloat() / path.need).coerceIn(0f, 1f) else 0f)
                }
            }
            Spacer(Modifier.height(8.dp))
            val prizeStep = path.prizeStep
            val boost = path.boost
            when {
                path.owned -> Text(tr("Твоя"), style = MillidaType.rowTitle, color = colors.accent)
                path.done && prizeStep != null -> MPrimaryButton(tr("Забрать"), onClick = { acts.onStep(prizeStep.at) }, size = MButtonSize.Small, loading = acts.busy, icon = MIcons.gift)
                boost != null && boost.available && boost.missing > 0 ->
                    MSecondaryButton(tr("Докупить {n}", boost.missing) + " · ◆" + groupDigits(boost.price), onClick = { boostAsk = true }, size = MButtonSize.Small, enabled = !acts.busy)
            }
            // The star steps before the item: shards to take on the way.
            val ready = path.steps.filter { it.at <= path.stars && !it.claimed && it.reward.kind != "ITEM" }
            if (ready.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ready.forEach { step ->
                        MSecondaryButton(tr("Забрать") + " · +" + groupDigits(step.reward.amount), onClick = { acts.onStep(step.at) }, size = MButtonSize.Small, enabled = !acts.busy)
                    }
                }
            }
            if (path.tasks.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(tr("Задания"), style = MillidaType.small.copy(fontWeight = FontWeight.Bold), color = colors.fg)
                path.tasks.forEach { task ->
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(task.title, style = MillidaType.small, color = colors.fg, modifier = Modifier.weight(1f))
                        val progress = if (task.target > 0) "${trim(task.progress)}/${trim(task.target)}" + (if (task.unit.isNotBlank()) " " + task.unit else "") else ""
                        Text(progress, style = MillidaType.tabLabel, color = colors.fgSubtle)
                        Spacer(Modifier.width(6.dp))
                        Text("+${task.stars} ★", style = MillidaType.tabLabel.copy(fontWeight = FontWeight.Bold), color = if (task.earned >= task.stars && task.stars > 0) colors.accent else colors.fgMuted)
                    }
                }
            }
            if (path.plusHoursBoost > 1) {
                Spacer(Modifier.height(6.dp))
                Text(
                    if (path.plus) tr("PLUS: часы ×{n}", trim(path.plusHoursBoost)) else tr("С PLUS часы ×{n}", trim(path.plusHoursBoost)),
                    style = MillidaType.tabLabel,
                    color = Rarity.LEGENDARY.color,
                )
            }
        }
    }
    gold?.let { item ->
        MConfirmDialog(
            title = tr("Мастерская Деда Мороза"),
            text = tr("Взять золотую расцветку «{name}»? Выбрать можно одну.", item.name),
            confirm = tr("Взять"),
            onConfirm = {
                gold = null
                acts.onGold(item)
            },
            onDismiss = { gold = null },
            danger = false,
        )
    }
    if (boostAsk) {
        val boost = path.boost
        MConfirmDialog(
            title = tr("Докупить"),
            text = tr("Докупить звёзд: {n} за {price} рубинов?", boost?.missing ?: 0, groupDigits(boost?.price ?: 0)),
            confirm = tr("Докупить"),
            onConfirm = {
                boostAsk = false
                acts.onBoost(path)
            },
            onDismiss = { boostAsk = false },
            danger = false,
        )
    }
}

/** The week's parcel (desktop Earn.tsx ParcelBlock): hours of play, then one of three items' fragments. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeeklyParcelCard(parcel: WeeklyParcel, acts: WeeklyActs, modifier: Modifier = Modifier) {
    val colors = millida
    var pick by remember { mutableStateOf<RubyItem?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MSecHead(tr("Посылка недели"), aside = {
            if (parcel.resetsAt.isNotBlank()) {
                Text(if (parcel.claimedAt != null) tr("Новая через") else tr("Сгорит через"), style = MillidaType.small, color = colors.fgSubtle)
                Spacer(Modifier.width(4.dp))
                SecClock(parcel.resetsAt) {}
            }
        })
        MCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
            Text(tr("{have}/{need} ч", trim(parcel.hours), trim(parcel.need)), style = MillidaType.small, color = colors.fgMuted)
            MProgressBar(if (parcel.need > 0) (parcel.hours / parcel.need).toFloat().coerceIn(0f, 1f) else 0f)
            Spacer(Modifier.height(8.dp))
            val choices = parcel.choices.orEmpty()
            when {
                parcel.claimedAt != null -> Text(tr("Забрана"), style = MillidaType.rowTitle, color = colors.accent)
                !parcel.ready -> Text(tr("Ещё {n} ч в игре", trim(maxOf(0.0, parcel.need - parcel.hours))), style = MillidaType.small, color = colors.fgSubtle)
                choices.isNotEmpty() -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { item ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                ItemArt(item, side = 56.dp)
                                MSecondaryButton(item.name, onClick = { pick = item }, size = MButtonSize.Small, enabled = !acts.busy)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    MPrimaryButton(
                        if (pick == null) tr("Выбери одну") else tr("Забрать фрагменты"),
                        onClick = { pick?.let(acts.onParcel) },
                        enabled = pick != null && !acts.busy,
                        size = MButtonSize.Small,
                        icon = MIcons.gift,
                    )
                }
            }
        }
    }
}

private fun trim(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else ((value * 10).toLong() / 10.0).toString().replace('.', ',')
