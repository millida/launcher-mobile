package net.millida.launcher.core.input

/**
 * The launcher's text bar over the game passes what the player types into the
 * game's own field as keys. The bar never stands empty: an invisible [ANCHOR]
 * sits in front of the draft, so Backspace on an empty bar still reaches it.
 * A soft keyboard on a truly empty field swallows the key (it asks the field
 * to delete text that is not there), and the address the game had already
 * filled in could then be erased only by selecting it all.
 */
object TypingRelay {
    const val ANCHOR = "​"

    /** What to send to the game: [backspaces] first, then [typed]; [draft] is the bar's new text without the anchor. */
    data class Step(val backspaces: Int, val typed: String, val draft: String)

    fun shown(draft: String): String = ANCHOR + draft

    fun step(draft: String, next: String): Step {
        val clean = next.replace(ANCHOR, "")
        // The anchor itself was deleted: the key belongs to the game's field.
        // With a draft in the bar the cursor merely stood in front of it, and
        // the game's cursor is at the draft's end, so nothing is sent.
        if (!next.contains(ANCHOR) && clean == draft) {
            return Step(backspaces = if (draft.isEmpty()) 1 else 0, typed = "", draft = draft)
        }
        val common = draft.commonPrefixWith(clean).length
        return Step(
            backspaces = draft.codePointCount(common, draft.length),
            typed = clean.substring(common),
            draft = clean,
        )
    }
}
