package net.millida.launcher

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.party.Party
import net.millida.launcher.core.party.PartyClient
import net.millida.launcher.core.party.PartyChat
import net.millida.launcher.core.party.PartyCode
import net.millida.launcher.core.party.PartyRoom
import net.millida.launcher.core.party.PartyCodes
import net.millida.launcher.core.party.PartyInvite
import net.millida.launcher.core.party.PartyLaunch
import net.millida.launcher.core.party.PartyTarget

data class PartyState(
    val me: String = "",
    val party: Party? = null,
    val invites: List<PartyInvite> = emptyList(),
    val code: PartyCode? = null,
    /** The leader went to a server: «зайти тоже?» waits for this player's word. */
    val call: PartyLaunch? = null,
    /** A `millida://party/<code>` link waiting for «Вступить». */
    val joinAsk: String? = null,
    val busy: Boolean = false,
    /** The age group open rooms are matched by; null — not asked yet. */
    val age: String? = null,
    /** «Найти пати»: the open rooms, null while loading. */
    val rooms: List<PartyRoom>? = null,
    val roomsError: String? = null,
)

/**
 * The party on the phone (desktop state/party.ts): gather friends, call one,
 * share a code, say «Готов», talk in the party chat and voice, find an open
 * room; when the leader goes to a server the others are asked to follow. A launch never starts a
 * game by itself: any page can fire a link, and a party is someone else's word.
 */
class PartyModel(
    auth: MillidaAuth,
    private val scope: CoroutineScope,
    private val notice: (String, Boolean) -> Unit,
) {
    private val client = PartyClient(auth)
    private val mutable = MutableStateFlow(PartyState())
    val state: StateFlow<PartyState> = mutable.asStateFlow()

    @Volatile
    private var lastSeq = Long.MAX_VALUE

    /** Polled while the launcher is on screen; a launch the first look sees is old news, not a call. */
    fun refresh() {
        scope.launch {
            val loaded = try {
                withContext(Dispatchers.IO) { client.load() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return@launch
            }
            val party = loaded.party
            val launch = party?.launch
            val seen = lastSeq
            lastSeq = launch?.seq ?: 0L
            val call = if (seen == Long.MAX_VALUE || party == null || party.leader(loaded.me)) null else PartyCodes.launchToRun(launch, seen, System.currentTimeMillis())
            mutable.update { it.copy(me = loaded.me, party = party, invites = loaded.invites, call = call ?: it.call?.takeIf { party != null }, age = loaded.safety.ageBracket ?: it.age) }
        }
    }

    fun create() = act(tr("Не удалось собрать пати")) { client.create() }

    fun leave() = act(tr("Не удалось выйти из пати")) {
        client.leave()
        null
    }

    fun invite(userId: String, nick: String) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (mutable.value.party == null) client.create()?.let { party -> mutable.update { it.copy(party = party) } }
                    client.invite(userId)
                }
                notice(tr("Приглашение в пати") + " · " + nick, false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notice(error.message ?: tr("Приглашение не ушло"), true)
            }
        }
    }

    fun showCode() {
        scope.launch {
            try {
                val code = withContext(Dispatchers.IO) {
                    if (mutable.value.party == null) client.create()?.let { party -> mutable.update { it.copy(party = party) } }
                    client.code()
                }
                mutable.update { it.copy(code = code) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notice(error.message ?: tr("Не удалось получить код"), true)
            }
        }
    }

    fun hideCode() = mutable.update { it.copy(code = null) }

    fun askJoin(code: String) {
        if (PartyCodes.valid(code)) mutable.update { it.copy(joinAsk = PartyCodes.normalize(code)) }
    }

    fun dismissJoin() = mutable.update { it.copy(joinAsk = null) }

    fun joinByCode(code: String) {
        mutable.update { it.copy(joinAsk = null) }
        act(tr("Не удалось войти в пати")) { client.join(code) }
    }

    fun accept(invite: PartyInvite) = act(tr("Не удалось войти в пати")) {
        client.accept(invite.id).also { mutable.update { s -> s.copy(invites = s.invites - invite) } }
    }

    fun decline(invite: PartyInvite) {
        mutable.update { it.copy(invites = it.invites - invite) }
        scope.launch { runCatching { withContext(Dispatchers.IO) { client.decline(invite.id) } } }
    }

    /** The leader goes to [address]: the party follows if its players say yes. */
    fun leaderJoins(address: String, name: String, version: String) {
        val current = mutable.value
        val party = current.party ?: return
        if (!party.leader(current.me) || !party.withOthers) return
        scope.launch {
            try {
                val after = withContext(Dispatchers.IO) { client.launch(PartyTarget("server", address, version, name, version), address) }
                after?.launch?.let { lastSeq = it.seq }
                notice(tr("Пати заходит на сервер {server}", name), false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notice(error.message ?: tr("Не удалось запустить пати"), true)
            }
        }
    }

    fun dismissCall() = mutable.update { it.copy(call = null) }

    fun setReady(ready: Boolean) = act(tr("Не удалось отметить готовность")) { client.ready(ready) }

    fun sendChat(text: String) {
        val line = PartyChat.clean(text)
        if (line.isEmpty()) return
        act(tr("Сообщение не ушло")) { client.chat(line) }
    }

    fun kick(userId: String) = act(tr("Не удалось исключить")) { client.kick(userId) }

    fun promote(userId: String) = act(tr("Не удалось передать лидерство")) { client.promote(userId) }

    fun loadRooms() {
        mutable.update { it.copy(rooms = null, roomsError = null) }
        scope.launch {
            try {
                val rooms = withContext(Dispatchers.IO) { client.rooms() }
                mutable.update { it.copy(rooms = rooms) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutable.update { it.copy(rooms = emptyList(), roomsError = error.message ?: tr("Комнаты не загрузились")) }
            }
        }
    }

    fun joinRoom(room: PartyRoom) = act(tr("Не удалось войти в комнату")) { client.joinRoom(room.id) }

    /** Gathers an open room: a party is made first when there is none. */
    fun openRoom(target: PartyTarget) = act(tr("Не удалось собрать комнату")) {
        if (mutable.value.party == null) client.create()
        client.openRoom(target, open = true)
    }

    fun closeRoom() = act(tr("Не удалось закрыть комнату")) { client.closeRoom() }

    fun setAge(bracket: String) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { client.setAge(bracket) }
                mutable.update { it.copy(age = bracket) }
                loadRooms()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notice(error.message ?: tr("Не удалось сохранить возраст"), true)
            }
        }
    }

    fun signedOut() {
        lastSeq = Long.MAX_VALUE
        mutable.value = PartyState()
    }

    private fun act(fallback: String, block: suspend () -> Party?) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true) }
        scope.launch {
            try {
                val party = withContext(Dispatchers.IO) { block() }
                mutable.update { it.copy(party = party, busy = false, code = if (party == null) null else it.code) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutable.update { it.copy(busy = false) }
                notice(error.message ?: fallback, true)
            }
        }
    }
}
