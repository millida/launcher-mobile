package net.millida.launcher.ui.shop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.millida.launcher.ShopModel
import net.millida.launcher.ShopState
import net.millida.launcher.TaskDone
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.rubies.SocialTasks
import net.millida.launcher.core.rubies.TaskFailure
import net.millida.launcher.core.rubies.TaskKind
import net.millida.launcher.core.rubies.TaskStep
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MCard
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MSecHead
import net.millida.launcher.ui.MSecondaryButton
import net.millida.launcher.ui.MillidaCut
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.groupDigits
import net.millida.launcher.ui.millida
import net.millida.launcher.ui.pixelSurface

/** Kinds the block can show at all: a paid tile that folded away is gone until the next start. */
internal fun shownTasks(shop: ShopState): List<TaskKind> = TaskKind.entries.filter { kind ->
    val done = shop.taskDone[kind]
    if (done != null) !done.gone else shop.taskStep(kind) != TaskStep.HIDDEN
}

/**
 * «Задания»: Telegram and Discord in one block (desktop `SocialTasks.tsx`,
 * reworked 26.10.2026). One tile per task: the service's sign, the reward, a
 * bar of three steps (link → subscribe → check), one line on what to do now
 * and one main button. A paid tile says «Начислено» and folds away; with no
 * tasks left there is no block.
 */
@Composable
internal fun TasksBlock(shop: ShopState, model: ShopModel, modifier: Modifier = Modifier) {
    val kinds = shownTasks(shop)
    if (kinds.isEmpty()) return
    val total = SocialTasks.totalReward(
        shop.telegram.takeIf { shop.taskDone[TaskKind.TELEGRAM] == null },
        shop.discord.takeIf { shop.taskDone[TaskKind.DISCORD] == null },
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MSecHead(tr("Задания"), aside = {
            if (total > 0) {
                MIcon(MIcons.ruby, size = 18.dp)
                Spacer(Modifier.width(4.dp))
                Text("+" + groupDigits(total), style = MillidaType.pixel, color = millida.fg, maxLines = 1)
            }
        })
        for (kind in kinds) {
            AnimatedVisibility(visible = shop.taskDone[kind]?.gone != true, exit = shrinkVertically() + fadeOut()) {
                TaskTile(kind, shop, model)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskTile(kind: TaskKind, shop: ShopState, model: ShopModel) {
    val colors = millida
    val tg = kind == TaskKind.TELEGRAM
    val done: TaskDone? = shop.taskDone[kind]
    val step = shop.taskStep(kind).takeIf { it != TaskStep.HIDDEN } ?: TaskStep.CHECK
    val failure = if (done == null) shop.taskFailure(kind) else null
    val checking = shop.isBusy(kind.wire)
    val linking = !tg && shop.isBusy("discord-link")
    val amount = done?.amount?.takeIf { it > 0 } ?: (if (tg) shop.telegram?.amount else shop.discord?.amount) ?: 0L
    val linkedAs = if (tg) shop.telegram?.linkedAs?.takeIf { it.isNotBlank() } else null
    val line = when {
        done != null -> tr("Готово")
        failure != null -> failureLine(kind, failure, linkedAs)
        step == TaskStep.LINK -> if (tg) tr("Сначала привяжи Telegram к аккаунту") else tr("Сначала привяжи Discord к аккаунту")
        step == TaskStep.LINK_WAIT -> if (tg) tr("В боте нажми «Запустить» и вернись сюда") else tr("В браузере разреши доступ и вернись сюда")
        step == TaskStep.JOIN -> if (tg) tr("Подпишись на канал Millida") else tr("Вступи в Discord Millida")
        else -> if (tg) tr("Подпишись на канал и нажми «Проверить»") else tr("Зайди на сервер и нажми «Проверить»")
    }
    val lineColor = when {
        done != null -> colors.success
        failure == TaskFailure.MISS -> colors.warning
        failure != null -> colors.danger
        else -> colors.fgSubtle
    }
    val fill = if (done != null) SocialTasks.SEGMENTS else step.fill
    val joinLabel = if (tg) tr("Подписаться") else tr("Вступить")
    MCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MIcon(if (tg) MIcons.telegram else MIcons.discord, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (tg) "Telegram" else "Discord", style = MillidaType.rowTitle.copy(fontWeight = FontWeight.Black), color = colors.fg, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (done != null || failure != null) {
                        MIcon(if (done != null) MIcons.check else MIcons.alert, size = 13.dp, color = lineColor)
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(if (checking) tr("Проверяем…") else line, style = MillidaType.small, color = lineColor)
                }
            }
            Spacer(Modifier.width(10.dp))
            MIcon(MIcons.ruby, size = 22.dp)
            Spacer(Modifier.width(4.dp))
            Text("+" + groupDigits(amount), style = MillidaType.pixelLarge.copy(fontSize = 20.sp), color = colors.fg, maxLines = 1)
        }
        Spacer(Modifier.height(10.dp))
        StepBar(fill, waiting = done == null && (checking || step == TaskStep.LINK_WAIT))
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                done != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    MIcon(MIcons.check, size = 16.dp, color = colors.success)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Начислено"), style = MillidaType.rowTitle.copy(fontWeight = FontWeight.Bold), color = colors.success)
                }
                step == TaskStep.CHECK -> {
                    if (tg && failure == TaskFailure.MISS) {
                        MSecondaryButton(tr("Другой аккаунт"), onClick = model::relinkTelegram, enabled = !checking, size = MButtonSize.Small)
                    }
                    MSecondaryButton(joinLabel, onClick = { model.openTask(kind) }, enabled = !checking, size = MButtonSize.Small)
                    MPrimaryButton(
                        tr("Проверить"),
                        onClick = { model.goTask(kind) },
                        enabled = failure != TaskFailure.TAKEN,
                        size = MButtonSize.Small,
                        loading = checking,
                    )
                }
                step == TaskStep.JOIN -> MPrimaryButton(joinLabel, onClick = { model.goTask(kind) }, icon = if (tg) MIcons.telegram else MIcons.discord, size = MButtonSize.Small)
                step == TaskStep.LINK -> MPrimaryButton(tr("Привязать"), onClick = { model.goTask(kind) }, size = MButtonSize.Small, loading = linking)
                else -> MSecondaryButton(tr("Привязать"), onClick = { model.goTask(kind) }, size = MButtonSize.Small, loading = linking)
            }
        }
    }
}

@Composable
private fun StepBar(fill: Int, waiting: Boolean) {
    val colors = millida
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(SocialTasks.SEGMENTS) { index ->
            val tone: Color = when {
                index < fill -> colors.accent
                waiting && index == fill -> colors.warning
                else -> colors.inset
            }
            Box(Modifier.weight(1f).height(6.dp).pixelSurface(tone, MillidaCut.badge))
        }
    }
}

private fun failureLine(kind: TaskKind, why: TaskFailure, linkedAs: String?): String = when {
    why == TaskFailure.MISS && kind == TaskKind.TELEGRAM && linkedAs != null ->
        tr("Подписки не видно у @{name} — подпишись с него или привяжи другой Telegram", linkedAs)
    why == TaskFailure.MISS -> if (kind == TaskKind.TELEGRAM) tr("Не нашли подписку — подпишись и проверь ещё раз") else tr("Тебя нет на сервере — вступи и проверь ещё раз")
    why == TaskFailure.TAKEN -> tr("Этот аккаунт уже получил награду на другом профиле")
    why == TaskFailure.LINK -> tr("Не получилось открыть привязку Discord, попробуй ещё раз")
    why == TaskFailure.AUTH -> tr("Сессия истекла — войди заново")
    else -> tr("Нет ответа — попробуй ещё раз")
}
