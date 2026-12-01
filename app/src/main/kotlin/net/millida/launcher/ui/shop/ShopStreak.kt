package net.millida.launcher.ui.shop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.i18n.trPlural
import net.millida.launcher.core.rubies.DailyLadder
import net.millida.launcher.core.rubies.LadderStep
import net.millida.launcher.core.rubies.RubyReward
import net.millida.launcher.core.rubies.Streak
import net.millida.launcher.ui.MBottomSheet
import net.millida.launcher.ui.MButtonSize
import net.millida.launcher.ui.MCard
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MPrimaryButton
import net.millida.launcher.ui.MSecondaryButton
import net.millida.launcher.ui.MTextButton
import net.millida.launcher.ui.MillidaCut
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.Rarity
import net.millida.launcher.ui.groupDigits
import net.millida.launcher.ui.millida
import net.millida.launcher.ui.mixSrgb
import net.millida.launcher.ui.pixelSurface

private val CARD_WIDTH = 132.dp

/** Winter accent of the calendar: ice blue, as the desktop's `.bp.newyear`. */
private val ICE = androidx.compose.ui.graphics.Color(0xFF7FD4FF)

/**
 * The New Year calendar v3 (desktop StreakPass, 01.12.2026): the fire is
 * December days in a row and the rewards stand on its milestones, the final
 * one the angel wings for everybody. A missed day burns the fire; it comes
 * back once a season, for rubies or free with PLUS. Diamond opens it all.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StreakPassCard(
    ladder: DailyLadder,
    own: Boolean,
    claiming: Boolean,
    plusPrice: String,
    onClaim: (Int, Boolean) -> Unit,
    onClaimAll: () -> Unit,
    onRestore: () -> Unit,
    onPlus: () -> Unit,
    fireOutSeen: (String) -> Boolean,
    markFireOutSeen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = millida
    val ready = Streak.ready(ladder)
    val next = Streak.nextStep(ladder)
    val goal = Streak.goal(ladder)
    val goalText = when (goal) {
        Streak.Goal.Got -> tr("крылья твои")
        Streak.Goal.Ready -> tr("крылья ждут")
        Streak.Goal.Lost -> tr("крылья потеряны")
        is Streak.Goal.Ahead -> if (goal.days == 0) tr("крылья ждут") else tr("до крыльев {days}", daysWord(goal.days))
    }
    val burn = ladder.burn
    var outClosed by rememberSaveable(burn?.from) { mutableStateOf(false) }
    val showOut = burn != null && !ladder.diamond && !outClosed && !fireOutSeen(burn.from)

    MCard(modifier = modifier, contentPadding = 14.dp, background = ICE.mixSrgb(colors.surface, 0.10f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MIcon(MIcons.flame, size = 30.dp, color = if (ladder.fire > 0) Rarity.LEGENDARY.color else colors.fgFaint)
            Spacer(Modifier.width(8.dp))
            Text(ladder.fire.toString(), style = MillidaType.pixelLarge.copy(fontSize = 30.sp), color = colors.fg)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("Новогодний календарь"), style = MillidaType.rowTitle.copy(fontWeight = FontWeight.Black), color = colors.fg, maxLines = 1)
                Text(tr("подряд") + " · " + goalText, style = MillidaType.small, color = if (goal == Streak.Goal.Lost) colors.danger else colors.fgSubtle, maxLines = 1)
            }
        }
        val restore = ladder.restore
        if (restore != null && burn == null && !ladder.diamond) {
            Spacer(Modifier.height(8.dp))
            MSecondaryButton(
                tr("Пропущено дней: {n}", restore.missed) + " · " + if (restore.cost > 0) "◆" + groupDigits(restore.cost) else tr("Бесплатно"),
                onClick = onRestore,
                icon = MIcons.flame,
                size = MButtonSize.Small,
                enabled = !claiming,
            )
        }
        Spacer(Modifier.height(10.dp))
        when {
            ready.isNotEmpty() -> MPrimaryButton(
                if (ready.size > 1) tr("Забрать всё ({size})", ready.size) else tr("Забрать"),
                onClick = { if (ready.size == 1) onClaim(ready[0].first, ready[0].second) else onClaimAll() },
                modifier = Modifier.fillMaxWidth(),
                icon = MIcons.gift,
                size = MButtonSize.Large,
                loading = claiming,
            )
            ladder.daysLeft > 1 && !ladder.diamond -> {
                val now by rememberNow(30_000L)
                Text(
                    tr("Следующий огонёк через {time}", leftLabel(maxOf(0L, nextMoscowMidnight(now) - now))),
                    style = MillidaType.small.copy(fontWeight = FontWeight.Bold),
                    color = colors.fgMuted,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        DiamondStrip(ladder.diamond, onPlus)
        if (!own) {
            Spacer(Modifier.height(6.dp))
            MTextButton(tr("Открыть PLUS") + if (plusPrice.isNotEmpty()) " · " + tr("{price}/мес", plusPrice) else "", onClick = onPlus, icon = MIcons.crown)
        }
        Spacer(Modifier.height(10.dp))
        val rail = rememberLazyListState()
        val focus = ladder.steps.indexOfFirst { it.freeState == Streak.READY || it.plusState == Streak.READY }
            .takeIf { it >= 0 } ?: ladder.steps.indexOf(next).takeIf { it >= 0 } ?: 0
        LaunchedEffect(focus) { rail.scrollToItem(maxOf(0, focus - 1)) }
        LazyRow(state = rail, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ladder.steps, key = { it.at }) { step ->
                StepColumn(step, ladder, own, isNext = step == next, claiming = claiming, onClaim = onClaim, onPlus = onPlus)
            }
        }
    }

    if (showOut && burn != null) {
        FireOut(
            ladder = ladder,
            own = own,
            busy = claiming,
            onRestore = {
                markFireOutSeen(burn.from)
                outClosed = true
                onRestore()
            },
            onPlus = onPlus,
            onClose = {
                markFireOutSeen(burn.from)
                outClosed = true
            },
        )
    }
}

@Composable
private fun DiamondStrip(diamond: Boolean, onPlus: () -> Unit) {
    val colors = millida
    val tone = Rarity.RARE.color
    Row(
        Modifier
            .fillMaxWidth()
            .pixelSurface(tone.mixSrgb(colors.surface2, 0.16f), MillidaCut.control)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MIcon(MIcons.gem, size = 18.dp, color = tone)
        Spacer(Modifier.width(8.dp))
        if (diamond) {
            Text(tr("Diamond: весь календарь твой"), style = MillidaType.small.copy(fontWeight = FontWeight.Bold), color = colors.fg)
        } else {
            Column(Modifier.weight(1f)) {
                Text(tr("Diamond — всё сразу"), style = MillidaType.small.copy(fontWeight = FontWeight.Bold), color = colors.fg)
                Text(tr("Все вехи обеих строк, без огонька"), style = MillidaType.small, color = colors.fgSubtle)
            }
            MTextButton(tr("Открыть Diamond"), onClick = onPlus)
        }
    }
}

@Composable
private fun StepColumn(
    step: LadderStep,
    ladder: DailyLadder,
    own: Boolean,
    isNext: Boolean,
    claiming: Boolean,
    onClaim: (Int, Boolean) -> Unit,
    onPlus: () -> Unit,
) {
    val colors = millida
    Column(Modifier.width(CARD_WIDTH), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val flag = when {
            isNext -> {
                val wait = Streak.daysTo(ladder, step.at)
                tr("Следующая") + " · " + if (wait > 0) tr("через {n} дн.", wait) else tr("Сегодня")
            }
            step.at == ladder.final && step.freeState != Streak.CLAIMED -> tr("Финал")
            else -> ""
        }
        Text(flag, style = MillidaType.tabLabel.copy(fontWeight = FontWeight.Black), color = if (isNext) ICE else Rarity.LEGENDARY.color, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            MIcon(MIcons.flame, size = 13.dp, color = if (ladder.best >= step.at || ladder.diamond) Rarity.LEGENDARY.color else colors.fgFaint)
            Spacer(Modifier.width(4.dp))
            Text(tr("Огонёк {n}", step.at), style = MillidaType.small.copy(fontWeight = FontWeight.Bold), color = colors.fg)
        }
        StepCard(step.free, step.freeState, plusRow = false, step, ladder, own, claiming, onClaim, onPlus)
        StepCard(step.plus, step.plusState, plusRow = true, step, ladder, own, claiming, onClaim, onPlus)
    }
}

@Composable
private fun StepCard(
    list: List<RubyReward>,
    state: String,
    plusRow: Boolean,
    step: LadderStep,
    ladder: DailyLadder,
    own: Boolean,
    claiming: Boolean,
    onClaim: (Int, Boolean) -> Unit,
    onPlus: () -> Unit,
) {
    val colors = millida
    val reached = ladder.diamond || ladder.best >= step.at
    val shut = !reached && state != Streak.MISSED && state != Streak.CLAIMED
    val gold = Rarity.LEGENDARY.color
    val fill = when {
        state == Streak.READY -> (if (plusRow) gold else colors.accent).mixSrgb(colors.surface2, 0.3f)
        plusRow -> gold.mixSrgb(colors.surface2, 0.12f)
        else -> colors.surface2
    }
    val interaction = remember { MutableInteractionSource() }
    val tap: (() -> Unit)? = when {
        state == Streak.READY && !claiming -> ({ onClaim(step.at, plusRow) })
        state == Streak.LOCKED -> onPlus
        else -> null
    }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp)
            .pixelSurface(fill, MillidaCut.plate)
            .then(if (tap != null) Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = tap) else Modifier)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.height(54.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                list.take(2).forEach { reward ->
                    RewardGlyph(reward.kind, side = if (list.size > 1) 36.dp else 48.dp, tier = reward.tier, item = reward.item, alpha = if (state == Streak.CLAIMED || state == Streak.MISSED) 0.4f else 1f)
                }
            }
            when {
                shut -> MIcon(MIcons.lock, size = 18.dp, color = colors.fgMuted, modifier = Modifier.align(Alignment.TopEnd))
                state == Streak.CLAIMED -> MIcon(MIcons.check, size = 18.dp, color = colors.accent, modifier = Modifier.align(Alignment.TopEnd))
            }
        }
        Text(
            list.joinToString(" + ") { it.item?.name?.takeIf { name -> name.isNotBlank() } ?: it.label() },
            style = MillidaType.small,
            color = colors.fg,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        // The season's final pair and the paid row's winter exclusive say whose they are (desktop SeasonPass).
        val exclusive = list.any { it.kind == "FRAGMENTS" && it.assembles && it.exclusive }
        val only = list.firstOrNull { it.kind == "ITEM" && !it.only.isNullOrBlank() }?.only
        if (exclusive || only != null) {
            Text(
                listOfNotNull(
                    tr("Эксклюзив").takeIf { exclusive },
                    only?.let { if (it == "DIAMOND") tr("Только Diamond") else tr("Только PLUS") },
                ).joinToString(" · "),
                style = MillidaType.tabLabel.copy(fontWeight = FontWeight.Black),
                color = Rarity.MYTHIC.color,
                maxLines = 1,
            )
        }
        val (value, estimated) = Streak.value(list)
        if (value > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text((if (estimated) "≈" else "") + "◆" + groupDigits(value), style = MillidaType.tabLabel.copy(textDecoration = TextDecoration.LineThrough), color = colors.fgFaint)
                Text(if (plusRow && !own) tr("С PLUS") else tr("Бесплатно"), style = MillidaType.tabLabel.copy(fontWeight = FontWeight.Bold), color = colors.accentText)
            }
        }
        val (tag, tone) = when {
            state == Streak.READY -> tr("Забрать") to (if (plusRow) gold else colors.accent)
            state == Streak.CLAIMED -> tr("Получено") to colors.fgSubtle
            state == Streak.MISSED -> tr("Потеряно") to colors.danger
            shut -> tr("Нужно {n} подряд", step.at) to colors.fgMuted
            else -> tr("Открыть PLUS") to gold
        }
        Text(tag, style = MillidaType.tabLabel.copy(fontWeight = FontWeight.Black), color = tone, maxLines = 1)
    }
}

/** «Огонёк погас — серия с нуля»: what burned and how to bring it back, once per burn. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FireOut(ladder: DailyLadder, own: Boolean, busy: Boolean, onRestore: () -> Unit, onPlus: () -> Unit, onClose: () -> Unit) {
    val colors = millida
    val burn = ladder.burn ?: return
    val lost = remember(ladder, own) { Streak.lost(ladder, own) }
    val sum = lost.sumOf { (_, reward) -> Streak.value(listOf(reward)).first }
    val restore = ladder.restore
    MBottomSheet(onDismiss = onClose, title = tr("Огонёк погас")) {
        Text(tr("Серия с нуля · было {n} подряд", burn.lost), style = MillidaType.body, color = colors.fgMuted)
        if (lost.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Потеряно"), style = MillidaType.rowTitle, color = colors.fg, modifier = Modifier.weight(1f))
                if (sum > 0) Text("◆" + groupDigits(sum), style = MillidaType.small.copy(textDecoration = TextDecoration.LineThrough), color = colors.fgFaint)
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lost.forEach { (at, reward) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        RewardGlyph(reward.kind, side = 44.dp, tier = reward.tier, item = reward.item, alpha = 1f)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MIcon(MIcons.flame, size = 11.dp, color = colors.fgFaint)
                            Text(at.toString(), style = MillidaType.tabLabel, color = colors.fgSubtle)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (restore != null) {
            Text(tr("Восстановить:") + " ◆" + groupDigits(restore.price) + " · " + tr("или бесплатно с PLUS"), style = MillidaType.small, color = colors.fgMuted)
            Spacer(Modifier.height(8.dp))
            if (restore.cost == 0L) {
                MPrimaryButton(tr("Восстановить бесплатно"), onClick = onRestore, modifier = Modifier.fillMaxWidth(), icon = MIcons.flame, loading = busy)
            } else {
                MPrimaryButton(tr("Восстановить") + " · ◆" + groupDigits(restore.cost), onClick = onRestore, modifier = Modifier.fillMaxWidth(), icon = MIcons.flame, loading = busy)
                Spacer(Modifier.height(6.dp))
                MSecondaryButton(tr("Бесплатно с PLUS"), onClick = onPlus, modifier = Modifier.fillMaxWidth(), icon = MIcons.crown)
            }
            Spacer(Modifier.height(6.dp))
        }
        MTextButton(if (restore != null) tr("Начать заново") else tr("Понятно"), onClick = onClose, modifier = Modifier.fillMaxWidth())
    }
}

private fun daysWord(n: Int): String = trPlural(n.toLong(), tr("{n} день", n), tr("{n} дня", n), tr("{n} дней", n))

