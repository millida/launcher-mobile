package net.millida.launcher.ui.shop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.millida.launcher.core.i18n.I18n
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.rubies.EconomyAchievement
import net.millida.launcher.ui.MBadge
import net.millida.launcher.ui.MCard
import net.millida.launcher.ui.MIcon
import net.millida.launcher.ui.MIcons
import net.millida.launcher.ui.MProgressBar
import net.millida.launcher.ui.MSecHead
import net.millida.launcher.ui.MillidaType
import net.millida.launcher.ui.groupDigits
import net.millida.launcher.ui.millida
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor

/** Hours and minutes of the two time-counted achievements (desktop Earn.tsx ACH_UNIT). */
private fun achievementProgress(a: EconomyAchievement): String? {
    val progress = a.progress ?: return null
    val target = a.target ?: return null
    fun hours(v: Double): String = (floor(v * 10) / 10).let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString().replace('.', ',') }
    return when (a.code) {
        "ny_frost" -> hours(progress) + "/" + tr("{n} ч", hours(target))
        "ny_voice" -> hours(progress) + "/" + tr("{n} мин", hours(target))
        else -> "${progress.toLong()}/${target.toLong()}"
    }
}

/** «14 декабря» by Moscow time, in the app's language. */
internal fun mskDayMonth(iso: String): String? = try {
    DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag(I18n.code)).withZone(ZoneId.of("Europe/Moscow")).format(Instant.parse(iso))
} catch (broken: Exception) {
    null
}

/**
 * «Новогодние достижения» (desktop Earn.tsx EventAchievements): the event's
 * achievements with their progress and reward. The service grants the reward by
 * itself; one whose model is not ready yet says when it comes.
 */
@Composable
internal fun EventAchievementsCard(list: List<EconomyAchievement>, modifier: Modifier = Modifier) {
    if (list.isEmpty()) return
    val colors = millida
    val now = System.currentTimeMillis()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val ends = list.mapNotNull { it.endsAt }.minOrNull()
        MSecHead(tr("Новогодние достижения"), aside = {
            MBadge("${list.count { it.done }}/${list.size}", colors.fgMuted, colors.surface2)
            if (ends != null) {
                Spacer(Modifier.width(6.dp))
                SecClock(ends) {}
            }
        })
        MCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
            list.forEachIndexed { index, a ->
                if (index > 0) Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    MIcon(if (a.done) MIcons.check else MIcons.trophy, size = 18.dp, color = if (a.done) colors.accent else colors.fgSubtle)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(a.title, style = MillidaType.small.copy(fontWeight = FontWeight.Bold), color = colors.fg)
                        val waits = a.rewardAt?.takeIf { a.done }?.let { at -> runCatching { Instant.parse(at).toEpochMilli() }.getOrNull()?.takeIf { it > now }?.let { at } }
                        when {
                            waits != null -> Text(tr("Награда придёт {date}", mskDayMonth(waits).orEmpty()), style = MillidaType.small, color = colors.fgSubtle)
                            !a.done && (a.target ?: 0.0) > 0 -> MProgressBar(((a.progress ?: 0.0) / (a.target ?: 1.0)).toFloat().coerceIn(0f, 1f))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        achievementProgress(a)?.takeIf { !a.done }?.let { Text(it, style = MillidaType.tabLabel, color = colors.fgSubtle) }
                        val reward = a.reward
                        val item = reward?.item
                        when {
                            item != null -> ItemArt(item, side = 32.dp)
                            reward != null && reward.amount > 0 -> Row(verticalAlignment = Alignment.CenterVertically) {
                                MIcon(MIcons.shard, size = 14.dp)
                                Text("+" + groupDigits(reward.amount), style = MillidaType.tabLabel, color = colors.fg)
                            }
                        }
                    }
                }
            }
        }
    }
}
