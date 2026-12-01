package net.millida.launcher.core.party

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.mojang.MojangJson

@Serializable
data class PartyTarget(val kind: String = "", val ref: String = "", val version: String = "", val title: String = "", val game: String = "")

@Serializable
data class PartyMember(val userId: String = "", val nickname: String = "", val avatarUrl: String? = null, val role: String = "member", val ready: Boolean = false)

/** Who talks in the party's voice right now (desktop PartyVoiceMember). */
@Serializable
data class PartyVoiceMember(val userId: String = "", val since: Long = 0, val muted: Boolean = false)

/** A line of the party chat; `system` lines are the service's own («зашёл», «Идём: …»). */
@Serializable
data class PartyChatLine(val id: String = "", val userId: String = "", val nickname: String = "", val text: String = "", val at: Long = 0, val system: Boolean = false)

@Serializable
data class PartyRoomState(val open: Boolean = false, val since: Long? = null)

@Serializable
data class PartyPerson(val userId: String = "", val nickname: String = "", val avatarUrl: String? = null)

/** An open room in the common list: who gathered it, where they go and how many seats are taken. */
@Serializable
data class PartyRoom(
    val id: String = "",
    val host: PartyPerson = PartyPerson(),
    val target: PartyTarget = PartyTarget(),
    val size: Int = 0,
    val capacity: Int = 0,
    val since: Long = 0,
    val members: List<PartyPerson> = emptyList(),
)

@Serializable
data class PartySafety(val ageBracket: String? = null, val newAccount: Boolean = false)

@Serializable
data class PartyLaunch(val seq: Long = 0, val at: Long = 0, val addr: String? = null, val target: PartyTarget = PartyTarget())

@Serializable
data class Party(
    val id: String = "",
    val leaderId: String = "",
    val capacity: Int = 0,
    val maxCapacity: Int = 0,
    val target: PartyTarget? = null,
    val members: List<PartyMember> = emptyList(),
    val launch: PartyLaunch? = null,
    val rev: Long = 0,
    val voice: List<PartyVoiceMember> = emptyList(),
    /** Absent on a service without the party chat yet. */
    val chat: List<PartyChatLine>? = null,
    val room: PartyRoomState? = null,
) {
    fun leader(me: String): Boolean = me.isNotEmpty() && leaderId == me

    val withOthers: Boolean get() = members.size > 1
}

@Serializable
data class PartyFrom(val userId: String = "", val nickname: String = "")

@Serializable
data class PartyInvite(val id: String = "", val partyId: String = "", val from: PartyFrom = PartyFrom(), val size: Int = 0, val capacity: Int = 0, val expiresAt: Long = 0)

@Serializable
data class PartyLoad(val me: String = "", val party: Party? = null, val invites: List<PartyInvite> = emptyList(), val safety: PartySafety = PartySafety())

@Serializable
private data class PartyRooms(val rooms: List<PartyRoom> = emptyList())

@Serializable
data class PartyCode(val code: String = "", val url: String = "", val expiresAt: Long = 0)

@Serializable
private data class PartyReply(val party: Party? = null)

/**
 * The party (desktop state/party.ts): friends who play together. Every action
 * answers with the whole party, so the screen shows what the service holds.
 */
class PartyClient(private val auth: MillidaAuth) {

    suspend fun load(): PartyLoad = MojangJson.decodeFromJsonElement(PartyLoad.serializer(), auth.authorizedElement("/party", "GET", null))

    suspend fun create(): Party? = call("")

    suspend fun leave(): Party? = call("/leave")

    suspend fun invite(userId: String) {
        auth.authorizedElement("/party/invite", "POST", buildJsonObject { put("userId", userId) })
    }

    suspend fun code(): PartyCode = MojangJson.decodeFromJsonElement(PartyCode.serializer(), auth.authorizedElement("/party/code", "POST", buildJsonObject { }))

    suspend fun join(code: String): Party? = call("/join", buildJsonObject { put("code", PartyCodes.normalize(code)) })

    suspend fun accept(inviteId: String): Party? = call("/invites/" + PartyCodes.segment(inviteId) + "/accept")

    suspend fun decline(inviteId: String) {
        auth.authorizedElement("/party/invites/" + PartyCodes.segment(inviteId) + "/decline", "POST", buildJsonObject { })
    }

    /** The leader goes to a server: it becomes the party's target and the others are called. */
    suspend fun launch(target: PartyTarget, addr: String): Party? {
        call(
            "/target",
            buildJsonObject {
                put(
                    "target",
                    buildJsonObject {
                        put("kind", target.kind)
                        put("ref", target.ref)
                        put("version", target.version)
                        put("title", target.title)
                        put("game", target.game)
                    },
                )
            },
        )
        return call("/launch", buildJsonObject { put("addr", addr) })
    }

    /** «Готов»: the leader sees who is ready before the launch. */
    suspend fun ready(ready: Boolean): Party? = call("/ready", buildJsonObject { put("ready", ready) })

    suspend fun chat(text: String): Party? = call("/chat", buildJsonObject { put("text", PartyChat.clean(text)) })

    suspend fun kick(userId: String): Party? = call("/kick", buildJsonObject { put("userId", userId) })

    suspend fun promote(userId: String): Party? = call("/promote", buildJsonObject { put("userId", userId) })

    /** Open rooms of the player's age group; their own is not in the list. */
    suspend fun rooms(): List<PartyRoom> =
        MojangJson.decodeFromJsonElement(PartyRooms.serializer(), auth.authorizedElement("/party/rooms", "GET", null)).rooms

    /** Gathers a room: says where they go and opens it for everybody ([open]) or for friends only. */
    suspend fun openRoom(target: PartyTarget, open: Boolean): Party? = call(
        "/room",
        buildJsonObject {
            put("target", targetJson(target))
            put("open", open)
        },
    )

    suspend fun closeRoom(): Party? = call("/room/close")

    suspend fun joinRoom(id: String): Party? = call("/rooms/" + PartyCodes.segment(id) + "/join")

    /** The age group rooms are matched by; asked once before the first room. */
    suspend fun setAge(bracket: String) {
        require(bracket in PartyChat.AGE_BRACKETS) { "bad age bracket" }
        auth.authorizedElement("/party/safety", "POST", buildJsonObject { put("ageBracket", bracket) })
    }

    private fun targetJson(target: PartyTarget) = buildJsonObject {
        put("kind", target.kind)
        put("ref", target.ref)
        put("version", target.version)
        put("title", target.title.take(64))
        put("game", target.game)
    }

    private suspend fun call(path: String, body: JsonObject = buildJsonObject { }): Party? =
        MojangJson.decodeFromJsonElement(PartyReply.serializer(), auth.authorizedElement("/party$path", "POST", body)).party
}

object PartyCodes {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val LENGTH = 8

    /** A launch starts anything on this phone only while it is fresh: a restart must not replay an old one. */
    const val LAUNCH_FRESH_MS = 120_000L

    /** The code from a pasted link or text: the last path part, letters and digits upper-cased. */
    fun normalize(raw: String): String =
        raw.trim().split('/').lastOrNull { it.isNotEmpty() }.orEmpty().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    fun valid(raw: String): Boolean = normalize(raw).let { code -> code.length == LENGTH && code.all { it in ALPHABET } }

    fun pretty(code: String): String = if (code.length == LENGTH) code.take(4) + "-" + code.drop(4) else code

    fun launchToRun(launch: PartyLaunch?, lastSeq: Long, now: Long): PartyLaunch? =
        launch?.takeIf { it.seq > lastSeq && now - it.at <= LAUNCH_FRESH_MS && !it.addr.isNullOrBlank() }

    internal fun segment(id: String): String {
        require(id.isNotBlank() && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) { "bad id" }
        return id
    }
}

object PartyChat {
    const val MAX_TEXT = 300

    /** Ids the service accepts for the age group (desktop AGE_BRACKETS). */
    val AGE_BRACKETS = listOf("u13", "13_15", "16_17", "adult")

    /** One printable line, as long as the service takes. */
    fun clean(raw: String): String = raw.replace(Regex("[\\u0000-\\u001f\\u007f]"), " ").trim().take(MAX_TEXT)

    /** The newest lines, oldest first, at most [limit]. */
    fun recent(lines: List<PartyChatLine>?, limit: Int): List<PartyChatLine> = lines.orEmpty().sortedBy { it.at }.takeLast(limit)
}
