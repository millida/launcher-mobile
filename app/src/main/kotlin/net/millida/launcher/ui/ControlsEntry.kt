package net.millida.launcher.ui

/**
 * «Управление» on the build screen: the button starts the game as usual and asks the
 * running game to open the layout editor at once, so the editor is one tap from the lobby.
 * Taken once by the game screen.
 */
object ControlsEntry {
    @Volatile
    private var pending = false

    fun request() {
        pending = true
    }

    fun take(): Boolean = pending.also { pending = false }

    fun clear() {
        pending = false
    }
}
