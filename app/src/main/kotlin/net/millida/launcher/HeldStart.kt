package net.millida.launcher

/**
 * A game that got ready while the launcher was not on screen: Android drops a screen started from
 * the background without a word, so the start waits here until the player is back.
 */
data class HeldStart(
    val profileId: String,
    val serverAddress: String,
    val serverName: String,
    val readyAtMs: Long,
) {
    /** A player who comes back much later came for something else. */
    fun due(nowMs: Long): Boolean = nowMs - readyAtMs in 0..KEEP_MS

    fun encode(): String = listOf(profileId, serverAddress, serverName, readyAtMs.toString())
        .joinToString("\n") { it.replace('\n', ' ') }

    companion object {
        const val KEEP_MS = 60 * 60_000L
        private const val FIELDS = 4

        fun decode(raw: String?): HeldStart? {
            val parts = raw?.split('\n')?.takeIf { it.size == FIELDS } ?: return null
            val readyAt = parts[3].toLongOrNull() ?: return null
            if (parts[0].isEmpty()) return null
            return HeldStart(parts[0], parts[1], parts[2], readyAt)
        }
    }
}
