package net.millida.launcher.core

import net.millida.launcher.core.content.BisectNext
import net.millida.launcher.core.content.ModBisect
import net.millida.launcher.core.content.ModDependencies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The crash-mod search (desktop bisect.rs tests). */
class ModBisectTest {

    private fun node(id: String, vararg depends: String) = ModDependencies.Node(setOf(id), depends.toSet(), id)

    private fun search(files: List<String>, graph: Map<String, ModDependencies.Node>, crashes: (Set<String>) -> Boolean): Pair<BisectNext, Int> {
        var state = ModBisect.start(files, emptyMap())!!
        repeat(20) {
            when (val next = ModBisect.plan(state, graph)) {
                is BisectNext.Test -> {
                    state = state.copy(testing = next.off)
                    val on = (state.crashing - next.off.toSet()).toSet()
                    state = ModBisect.answer(state, crashes(on))
                }
                else -> return next to state.step
            }
        }
        error("no answer")
    }

    @Test
    fun `виновник находится за log2 запусков`() {
        val files = (1..16).map { "mod%02d.jar".format(it) }
        val (next, steps) = search(files, emptyMap()) { on -> "mod11.jar" in on }
        assertEquals(BisectNext.Found("mod11.jar"), next)
        assertEquals(ModBisect.runsLeft(16), steps)
    }

    @Test
    fun `библиотеку не выключают отдельно от тех, кому она нужна`() {
        val files = listOf("a.jar", "b.jar", "lib.jar", "d.jar")
        val graph = mapOf("a.jar" to node("a", "lib"), "lib.jar" to node("lib"), "b.jar" to node("b"), "d.jar" to node("d"))
        val off = ModBisect.removable(graph, files, listOf("b.jar", "lib.jar"))
        assertEquals("lib нужна включённому a — остаётся", listOf("b.jar"), off)
        assertEquals(emptyList<String>(), ModBisect.removable(graph, listOf("a.jar", "lib.jar"), listOf("lib.jar")))
    }

    @Test
    fun `не моды и мало модов`() {
        val empty = ModBisect.start(listOf("a.jar", "b.jar"), emptyMap())!!.copy(suspects = emptyList())
        assertEquals("без всех подозреваемых всё равно вылет", BisectNext.NotMods, ModBisect.plan(empty, emptyMap()))
        assertNull("из одного мода искать не из чего", ModBisect.start(listOf("a.jar"), emptyMap()))
        assertTrue(ModBisect.runsLeft(1) == 0 && ModBisect.runsLeft(5) == 3)
    }

    @Test
    fun `вылет при любом наборе — догадка, проверка без него отдаёт «не моды»`() {
        val files = (1..8).map { "mod$it.jar" }
        var state = ModBisect.start(files, emptyMap())!!
        while (true) {
            val next = ModBisect.plan(state, emptyMap())
            if (next !is BisectNext.Test) break
            state = ModBisect.answer(state.copy(testing = next.off), crashed = true)
        }
        assertTrue("все запуски вылетали — виновник не подтверждён", state.suspects.size == 1 && !state.verified)
        val check = ModBisect.verify(state, emptyMap())!!
        assertEquals(state.suspects, check.testing)
        assertEquals(BisectNext.NotMods, ModBisect.plan(ModBisect.answer(check, crashed = true), emptyMap()))
    }

    @Test
    fun `последний подозреваемый, без которого запустилось, подтверждён`() {
        val state = ModBisect.start(listOf("a.jar", "b.jar"), emptyMap())!!.copy(testing = listOf("a.jar"))
        val after = ModBisect.answer(state, crashed = false)
        assertTrue(after.verified && after.suspects == listOf("a.jar"))
        assertNull("нужен другим — одного не выключить", ModBisect.verify(
            after.copy(crashing = listOf("a.jar", "b.jar")),
            mapOf("a.jar" to node("a"), "b.jar" to node("b", "a")),
        ))
    }
}
