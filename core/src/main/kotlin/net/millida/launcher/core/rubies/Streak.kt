package net.millida.launcher.core.rubies

/**
 * The New Year calendar v3 (desktop streak.ts): the fire is December days in a
 * row, rewards stand on its milestones, the final one is the angel wings for
 * everybody. Everything is read from the service's `ladder`.
 */
object Streak {
    const val READY = "ready"
    const val CLAIMED = "claimed"
    const val MISSED = "missed"
    const val FUTURE = "future"
    const val LOCKED = "locked"

    /** The rubies a reward is worth; estimated when an item is out of sale and priced by rarity. */
    fun value(list: List<RubyReward>): Pair<Long, Boolean> {
        var value = 0L
        var estimated = false
        for (reward in list) {
            if (reward.kind != "ITEM" || reward.value <= 0) continue
            value += reward.value
            estimated = estimated || reward.estimated
        }
        return value to estimated
    }

    /** Days until the fire reaches [at]: 0 — today (or already). Today's sign-in not yet counted is today. */
    fun daysTo(ladder: DailyLadder, at: Int): Int = maxOf(0, at - ladder.fire - if (ladder.litToday) 0 else 1)

    fun finalStep(ladder: DailyLadder): LadderStep? = ladder.steps.firstOrNull { it.at == ladder.final }

    /** The nearest milestone still ahead and still reachable. */
    fun nextStep(ladder: DailyLadder): LadderStep? = ladder.steps.firstOrNull { it.freeState == FUTURE }

    /** What burned: the free milestones no longer reachable and, for a subscriber, their PLUS row. */
    fun lost(ladder: DailyLadder, own: Boolean): List<Pair<Int, RubyReward>> = buildList {
        for (step in ladder.steps) {
            if (step.freeState == MISSED) step.free.forEach { add(step.at to it) }
            if (own && step.plusState == MISSED) step.plus.forEach { add(step.at to it) }
        }
    }

    sealed interface Goal {
        data object Got : Goal
        data object Ready : Goal
        data object Lost : Goal
        data class Ahead(val days: Int) : Goal
    }

    /** The final through the player's eyes: the wings are theirs, waiting, lost, or N days away. */
    fun goal(ladder: DailyLadder): Goal {
        val fin = finalStep(ladder) ?: return Goal.Lost
        return when (fin.freeState) {
            CLAIMED -> Goal.Got
            READY -> Goal.Ready
            MISSED -> Goal.Lost
            else -> Goal.Ahead(daysTo(ladder, fin.at))
        }
    }

    /** Every milestone row ready to take: (fire, plus row). */
    fun ready(ladder: DailyLadder): List<Pair<Int, Boolean>> = ladder.steps.flatMap { step ->
        listOfNotNull(
            (step.at to false).takeIf { step.freeState == READY },
            (step.at to true).takeIf { step.plusState == READY },
        )
    }
}
