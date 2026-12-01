package net.millida.launcher.core.content

import kotlinx.serialization.Serializable

/**
 * Finding the mod a crash comes from by switching halves off (desktop
 * bisect.rs). The player runs the build after each step and says whether it
 * crashed; the suspects halve each time. A half is never switched off together
 * with a mod that an enabled one still needs, or the test would crash for
 * another reason.
 */
@Serializable
data class BisectState(
    /** Every mod enabled when the search started: what «Вернуть всё как было» brings back. */
    val snapshot: List<String> = emptyList(),
    /** Mods that are still in the crashing set. */
    val crashing: List<String> = emptyList(),
    val suspects: List<String> = emptyList(),
    /** Switched off for the current run. */
    val testing: List<String> = emptyList(),
    val step: Int = 0,
    val titles: Map<String, String> = emptyMap(),
    /** The last answer was «Запустилось» with only the remaining suspect switched off: the culprit is proven, not guessed. */
    val verified: Boolean = false,
)

sealed interface BisectNext {
    data class Test(val off: List<String>) : BisectNext
    data class Found(val file: String) : BisectNext

    /** The suspects all need each other: nothing more can be split off. */
    data class Stuck(val left: List<String>) : BisectNext

    /** Without every suspect the game still crashes: not a mod. */
    data object NotMods : BisectNext
}

object ModBisect {
    const val STATE_FILE = "millida-bisect.json"
    private const val CHAIN_MAX = 8

    fun start(enabled: List<String>, titles: Map<String, String>, exclude: (String) -> Boolean = { false }): BisectState? {
        val snapshot = enabled.distinct().sorted()
        val suspects = snapshot.filterNot(exclude)
        if (suspects.size < 2) return null
        return BisectState(snapshot = snapshot, crashing = snapshot, suspects = suspects, titles = titles)
    }

    /** [part] minus what the mods left on still need, followed through a chain of up to eight links. */
    fun removable(graph: Map<String, ModDependencies.Node>, crashing: List<String>, part: List<String>): List<String> {
        val keep = HashSet<String>()
        repeat(CHAIN_MAX) {
            val leaving = part.filterNot { it in keep }
            if (leaving.isEmpty()) return leaving
            val staying = crashing.filterNot { it in leaving }
            val leavingIds = leaving.associateWith { graph[it]?.ids.orEmpty() }
            val stayingIds = staying.flatMap { graph[it]?.ids.orEmpty() }.toSet()
            val wanted = staying.flatMap { graph[it]?.depends.orEmpty() }.filterNot { it in stayingIds }.toSet()
            val needed = leavingIds.filterValues { ids -> ids.any { it in wanted } }.keys
            if (needed.isEmpty()) return leaving
            keep += needed
        }
        return emptyList()
    }

    fun plan(state: BisectState, graph: Map<String, ModDependencies.Node>): BisectNext {
        when (state.suspects.size) {
            0 -> return BisectNext.NotMods
            1 -> return BisectNext.Found(state.suspects.single())
        }
        val mid = (state.suspects.size + 1) / 2
        for (half in listOf(state.suspects.take(mid), state.suspects.drop(mid))) {
            val off = removable(graph, state.crashing, half)
            if (off.isNotEmpty()) return BisectNext.Test(off)
        }
        return BisectNext.Stuck(state.suspects)
    }

    /** A crash without [BisectState.testing] clears those mods; a clean run makes them the only suspects. */
    fun answer(state: BisectState, crashed: Boolean): BisectState {
        val tested = state.testing
        if (tested.isEmpty()) return state
        return if (crashed) {
            state.copy(crashing = state.crashing - tested.toSet(), suspects = state.suspects - tested.toSet(), testing = emptyList(), step = state.step + 1, verified = false)
        } else {
            val left = state.suspects.filter { it in tested }
            state.copy(suspects = left, testing = emptyList(), step = state.step + 1, verified = left.size == 1)
        }
    }

    /**
     * «Проверить без него»: one more run with only the last suspect switched off
     * (desktop bisect_verify). Null when other enabled mods need it, so it cannot
     * be switched off alone.
     */
    fun verify(state: BisectState, graph: Map<String, ModDependencies.Node>): BisectState? {
        if (state.suspects.size != 1) return null
        val off = removable(graph, state.crashing, state.suspects)
        if (off.isEmpty()) return null
        return state.copy(testing = off)
    }

    /** At most this many more runs: the suspects halve each time. */
    fun runsLeft(suspects: Int): Int = if (suspects <= 1) 0 else 32 - Integer.numberOfLeadingZeros(suspects - 1)
}
