package net.millida.launcher.core.rubies

import net.millida.launcher.core.account.MillidaRefusal
import net.millida.launcher.core.i18n.tr

/**
 * The New Year event's refusals (docs/NEW-YEAR-2026-API.md): 409 with a machine
 * `code` next to a Russian phrase. The generic 409 text («Занято — выбери другое
 * значение») misleads here, and the phrase alone is Russian for everyone.
 */
object EventRefusals {
    fun textOf(code: String?): String? = when (code) {
        "NO_FRAGMENTS" -> tr("Нет фрагментов этой вещи — докупить можно от одного")
        "FINAL_ITEM" -> tr("Финальную вещь сезона докупить нельзя")
        "SEASON_OVER" -> tr("Докупка закончилась 10 января")
        "ALREADY_SENT" -> tr("Письмо уже отправлено")
        "CLOSED" -> tr("Почта эльфов закрыта")
        else -> null
    }

    /** A known event refusal's text; anything else is left to the usual error texts. */
    fun text(error: Throwable): String? {
        val refusal = error as? MillidaRefusal ?: return null
        if (refusal.status != 409) return null
        return textOf(refusal.code)
    }
}
