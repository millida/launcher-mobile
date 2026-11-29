package net.millida.launcher.core

import net.millida.launcher.core.input.TypingRelay
import net.millida.launcher.core.input.TypingRelay.ANCHOR
import net.millida.launcher.core.input.TypingRelay.Step
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The text bar over the game: the game's server address field comes filled
 * with the last address, and the player has to be able to erase it with the
 * soft keyboard's Backspace, not only by selecting it all.
 */
class TypingRelayTest {

    private data class Case(val draft: String, val next: String, val expected: Step, val why: String)

    @Test
    fun keysReachTheGame() {
        listOf(
            Case("", "", Step(1, "", ""), "Backspace on an empty bar erases a letter in the game's field"),
            Case("", ANCHOR + "m", Step(0, "m", "m"), "a typed letter goes to the game"),
            Case("mc", ANCHOR + "m", Step(1, "", "m"), "Backspace inside the draft erases its last letter"),
            Case("mc", "mc", Step(0, "", "mc"), "the anchor deleted from in front of a draft sends nothing"),
            Case("mc", ANCHOR, Step(2, "", ""), "a cleared draft is erased in the game too"),
            Case("mc", "", Step(2, "", ""), "select all and delete erases only the draft, not the game's text"),
            Case("ab", ANCHOR + "aXb", Step(1, "Xb", "aXb"), "an edit in the middle retypes the tail"),
            Case("", "x" + ANCHOR, Step(0, "x", "x"), "a letter typed in front of the anchor still goes to the game"),
            Case("a😀", ANCHOR + "a", Step(1, "", "a"), "an emoji is one Backspace"),
        ).forEach { case ->
            assertEquals(case.why, case.expected, TypingRelay.step(case.draft, case.next))
        }
    }

    @Test
    fun theBarNeverStandsEmpty() {
        assertEquals(ANCHOR, TypingRelay.shown(""))
        assertEquals(ANCHOR + "play.millida.net", TypingRelay.shown("play.millida.net"))
    }
}
