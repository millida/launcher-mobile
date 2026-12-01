package net.millida.launcher.core

import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.rubies.ChestDrop
import net.millida.launcher.core.rubies.ChestVariant
import net.millida.launcher.core.rubies.PendingChest
import net.millida.launcher.core.rubies.RewardOwnership
import net.millida.launcher.core.rubies.RubyItem
import net.millida.launcher.core.rubies.UnseenChests
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A chest must never cost the player its rewards: desktop parity of
 * `unseenChests.ts` and `rewardOwnership.ts`.
 *
 * | вход                                                   | вердикт                                         |
 * | ------------------------------------------------------ | ----------------------------------------------- |
 * | отправлен, ответ потерян, служба больше не ждёт его    | открыть снова — служба вернёт сохранённое       |
 * | отправлен, служба всё ещё ждёт / уже предложен         | не трогаем                                      |
 * | показан / «уже открыт»                                 | забыт                                           |
 * | чужой игрок / вышел                                    | у каждого свой список, без входа — пусто        |
 * | мусор в хранилище / больше 20                          | пусто / последние 20                            |
 * | целая вещь, расцветка в выпадении                      | код с расцветкой один раз                       |
 * | фрагменты не собраны / дубликат                        | не выдача                                       |
 * | голый код в гардеробе ↔ расцветка в выпадении          | одно и то же — ложной жалобы нет                |
 */
class ChestReplayTest {

    private fun chest(id: String) = PendingChest(id = id, tier = "RARE", source = "daily", title = "Сундук", createdAt = "2026-11-26T10:00:00Z")

    @Test
    fun `потерянный ответ открывается снова, когда служба его больше не ждёт`() {
        val vault = MemoryVault()
        var user: String? = "u1"
        val store = UnseenChests(vault) { user }

        store.mark(chest("a"))
        store.mark(chest("b"))
        store.mark(chest("a"))
        assertEquals("повторная метка не дублирует", listOf("b", "a"), store.read().map { it.id })

        assertEquals("b ещё ждёт открытия — его не трогаем", listOf("a"), UnseenChests.toReplay(store.read(), listOf(chest("b")), emptySet()).map { it.id })
        assertEquals("уже предложен в этом запуске", emptyList<String>(), UnseenChests.toReplay(store.read(), listOf(chest("b")), setOf("a")).map { it.id })

        store.forget("a")
        assertEquals(listOf("b"), store.read().map { it.id })

        user = "u2"
        assertEquals("у другого игрока свой список", emptyList<PendingChest>(), store.read())
        user = null
        store.mark(chest("c"))
        assertEquals("без входа ничего не пишем", emptyList<PendingChest>(), store.read())
        user = "u1"
        store.forget("b")
        assertEquals("пустой список удаляется", null, vault.read("chest-unseen:u1"))
    }

    @Test
    fun `хранилище переживает мусор и держит последние 20`() {
        assertEquals(emptyList<PendingChest>(), UnseenChests.parseUnseen("{not json"))
        assertEquals(emptyList<PendingChest>(), UnseenChests.parseUnseen("""{"id":"a"}"""))
        assertEquals("без id или уровня — не сундук", listOf("ok"), UnseenChests.parseUnseen("""[{"id":""},{"id":"x"},{"id":"ok","tier":"RARE"}]""").map { it.id })
        var list = emptyList<PendingChest>()
        for (i in 1..25) list = UnseenChests.withUnseen(list, chest("c$i"))
        assertEquals(UnseenChests.KEEP, list.size)
        assertEquals("c6", list.first().id)
    }

    private fun item(code: String, duplicate: Boolean = false, variant: String? = "red") =
        ChestDrop(kind = "ITEM", rarity = "RARE", item = RubyItem(code = code, name = "Hat"), duplicate = duplicate, variant = variant?.let { ChestVariant(name = it) })

    @Test
    fun `выдача сверяется с гардеробом без ложных жалоб`() {
        assertEquals(listOf("HAT~red", "HAT~red"), RewardOwnership.grantedCodes(listOf(item("HAT"), item("HAT~red"))))
        val fragments = ChestDrop(kind = "FRAGMENTS", item = RubyItem(code = "HAT"), amount = 2, have = 2, need = 5)
        assertEquals("фрагменты и дубликаты не выдают вещь", emptyList<String>(), RewardOwnership.grantedCodes(listOf(fragments, item("HAT", duplicate = true))))
        assertEquals("собранные фрагменты — выдача", listOf("HAT"), RewardOwnership.grantedCodes(listOf(fragments.copy(completed = true))))

        assertEquals(emptyList<String>(), RewardOwnership.missing(listOf(item("HAT")), listOf("HAT~red")))
        assertEquals(listOf("HAT~red"), RewardOwnership.missing(listOf(item("HAT")), emptyList()))
        assertEquals("голый код покрывает расцветку", emptyList<String>(), RewardOwnership.missing(listOf(item("HAT")), listOf("HAT")))
        assertEquals("расцветка покрывает голую вещь", emptyList<String>(), RewardOwnership.missing(listOf(item("CAP", variant = null)), listOf("CAP~blue")))
        assertEquals(listOf("HAT~red"), RewardOwnership.missing(listOf(item("HAT")), listOf("HAT~blue", "CAP")))
    }
}
