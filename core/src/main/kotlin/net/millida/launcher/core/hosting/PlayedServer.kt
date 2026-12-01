package net.millida.launcher.core.hosting

import kotlinx.serialization.json.JsonObject

/** One server the player was invited to by Millida nickname (GET /hosting/played-servers). */
data class PlayedServer(
    val id: String,
    val name: String,
    val address: String,
    val version: String,
    val running: Boolean,
    val playersOnline: Int,
    val maxPlayers: Int,
    val icon: String?,
    val owner: String?,
    /** The owner pays: the player plays for free. */
    val paidByOwner: Boolean,
) {
    companion object {
        fun of(row: JsonObject): PlayedServer? {
            val id = row.str("id").takeIf { it.isNotBlank() } ?: return null
            return PlayedServer(
                id = id,
                name = row.str("name").ifBlank { row.str("address") },
                address = row.str("address"),
                version = row.str("version"),
                running = row.str("status") == "RUNNING",
                playersOnline = row.int("playersOnline"),
                maxPlayers = row.int("maxPlayers"),
                icon = row.str("icon").takeIf { it.startsWith("https://") },
                owner = row.str("owner").takeIf { it.isNotBlank() },
                paidByOwner = row.flag("paidByOwner"),
            )
        }
    }
}
