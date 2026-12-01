package net.millida.launcher.core.rubies

import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import net.millida.launcher.core.account.SecretVault
import net.millida.launcher.core.mojang.MojangJson

/**
 * Chests whose open was sent but whose rewards never reached the screen: the
 * answer was lost, or the app died with the roll in flight. Once the service
 * stops listing such a chest as pending it has already opened it, and a repeat
 * open replays the stored rewards instead of rolling new ones (millida-services
 * #123). Kept per Millida user, the last [KEEP]; desktop `unseenChests.ts`.
 */
class UnseenChests(private val store: SecretVault, private val userId: () -> String?) {

    fun mark(chest: PendingChest) = edit { withUnseen(it, chest) }

    fun forget(id: String) = edit { withoutUnseen(it, id) }

    fun read(): List<PendingChest> {
        val key = key() ?: return emptyList()
        return parseUnseen(store.read(key))
    }

    private fun key(): String? = userId()?.takeIf { it.isNotBlank() }?.let { KEY + it }

    /** Without storage the rewards still show in this run, only not after a restart. */
    private fun edit(change: (List<PendingChest>) -> List<PendingChest>) {
        val key = key() ?: return
        try {
            val next = change(parseUnseen(store.read(key)))
            if (next.isEmpty()) store.remove(key) else store.write(key, MojangJson.encodeToString(LIST, next))
        } catch (broken: RuntimeException) {
            // An unreadable vault must not cost the player the chest itself.
        }
    }

    companion object {
        const val KEEP = 20
        private const val KEY = "chest-unseen:"
        private val LIST = ListSerializer(PendingChest.serializer())

        fun parseUnseen(raw: String?): List<PendingChest> {
            if (raw.isNullOrBlank()) return emptyList()
            val list = try {
                MojangJson.decodeFromString(LIST, raw)
            } catch (broken: SerializationException) {
                return emptyList()
            } catch (broken: IllegalArgumentException) {
                return emptyList()
            }
            return list.filter { it.id.isNotBlank() && it.tier.isNotBlank() }.takeLast(KEEP)
        }

        fun withUnseen(list: List<PendingChest>, chest: PendingChest): List<PendingChest> =
            (list.filterNot { it.id == chest.id } + chest).takeLast(KEEP)

        fun withoutUnseen(list: List<PendingChest>, id: String): List<PendingChest> = list.filterNot { it.id == id }

        /** Sent, never shown, no longer pending, and not offered again in this run. */
        fun toReplay(unseen: List<PendingChest>, pending: List<PendingChest>, offered: Set<String>): List<PendingChest> {
            val waiting = pending.mapTo(HashSet()) { it.id }
            return unseen.filter { it.id !in waiting && it.id !in offered }
        }
    }
}
