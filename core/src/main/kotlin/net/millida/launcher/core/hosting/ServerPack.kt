package net.millida.launcher.core.hosting

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.mojang.MojangJson
import java.io.IOException
import java.net.URLEncoder

@Serializable
data class ServerPackFile(
    val source: String = "",
    val projectId: String? = null,
    val versionId: String? = null,
    val name: String = "",
    val versionName: String? = null,
    /** upload only: the owner's .mrpack, served by the API and checked against these. */
    val sha512: String? = null,
    val size: Long? = null,
)

/** Which build the phone made from which server's pack, and at which revision (desktop serverPack.ts boundBuild). */
data class ServerPackBuild(val profileId: String, val revision: String)

@Serializable
data class ServerPackAnswer(val serverId: String = "", val address: String = "", val pack: ServerPackFile? = null, val revision: String = "")

/**
 * The client pack a Millida hosting server publishes (desktop serverPack.ts):
 * GET /hosting/client/pack, public, asked with a 3 s cap so a join never waits
 * on it. Only a pack the phone can install by itself comes back here.
 */
class ServerPack(private val auth: MillidaAuth) {

    suspend fun of(address: String): ServerPackAnswer? {
        val key = address.trim().lowercase().takeIf { it.isNotEmpty() } ?: return null
        val raw = withTimeoutOrNull(TIMEOUT_MS) {
            try {
                auth.publicCall("/hosting/client/pack?address=" + URLEncoder.encode(key, "UTF-8"), "GET", null, callTimeoutMs = TIMEOUT_MS)
            } catch (unreachable: IOException) {
                null
            }
        } ?: return null
        val answer = try {
            MojangJson.decodeFromJsonElement(ServerPackAnswer.serializer(), raw)
        } catch (broken: SerializationException) {
            return null
        } catch (broken: IllegalArgumentException) {
            return null
        }
        return answer.takeIf { SAFE_ID.matches(it.serverId) && it.pack != null }
    }

    companion object {
        private const val TIMEOUT_MS = 3_000L
        private val SAFE_ID = Regex("^[A-Za-z0-9._-]{1,64}$")

        private val SHA512 = Regex("^[0-9a-fA-F]{128}$")

        /** A pack with what its installer needs: ids for Modrinth, CurseForge and FTB; for an upload its sha512 and size. */
        fun installable(pack: ServerPackFile): Boolean = when (pack.source) {
            "modrinth" -> pack.projectId?.let(SAFE_ID::matches) == true && pack.versionId?.let(SAFE_ID::matches) == true
            "curseforge", "ftb" -> pack.projectId?.all(Char::isDigit) == true && pack.projectId.isNotEmpty() && pack.projectId.length <= 12
            "upload" -> pack.sha512?.let(SHA512::matches) == true && (pack.size ?: 0) > 0
            else -> false
        }

        /** FTB and uploaded packs carry no version the build could be compared by: the server's revision decides. */
        fun byRevision(pack: ServerPackFile): Boolean = pack.source == "ftb" || pack.source == "upload"

        /** The bindings as one line for the phone's settings: `serverId=profileId|revision` joined by newlines. */
        fun encode(builds: Map<String, ServerPackBuild>): String =
            builds.entries.joinToString("\n") { (server, build) -> "$server=${build.profileId}|${build.revision}" }

        fun decode(raw: String?): Map<String, ServerPackBuild> = raw.orEmpty().lines().mapNotNull { line ->
            val server = line.substringBefore('=', "").takeIf(SAFE_ID::matches) ?: return@mapNotNull null
            val rest = line.substringAfter('=', "")
            val profile = rest.substringBefore('|', "").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            server to ServerPackBuild(profile, rest.substringAfter('|', ""))
        }.toMap()

        fun title(pack: ServerPackFile): String = pack.name + (pack.versionName?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
    }
}
