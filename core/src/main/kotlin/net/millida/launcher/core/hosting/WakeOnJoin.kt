package net.millida.launcher.core.hosting

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import net.millida.launcher.core.account.MillidaAuth
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * A Millida hosting server that sleeps and wakes when someone joins (desktop
 * wakeInfo.ts): GET /hosting/client/join-info is public. One question per
 * address per session, so a list of offline servers is not a stream of requests.
 */
class WakeOnJoin(private val auth: MillidaAuth) {
    private val asked = ConcurrentHashMap<String, Boolean>()

    /** True when joining [address] starts the server, so the first join takes up to a minute. */
    suspend fun wakes(address: String): Boolean {
        val key = address.trim().lowercase()
        if (key.isEmpty()) return false
        asked[key]?.let { return it }
        val answer = withTimeoutOrNull(TIMEOUT_MS) {
            try {
                auth.publicCall("/hosting/client/join-info?address=" + URLEncoder.encode(key, "UTF-8"), "GET", null, callTimeoutMs = TIMEOUT_MS) as? JsonObject
            } catch (unreachable: IOException) {
                null
            }
        }
        val wakes = answer != null && wakes(answer)
        asked[key] = wakes
        return wakes
    }

    companion object {
        private const val TIMEOUT_MS = 3_000L

        fun wakes(info: JsonObject): Boolean =
            (info["status"] as? JsonPrimitive)?.contentOrNull == "sleeping" && (info["joinStartsServer"] as? JsonPrimitive)?.booleanOrNull == true
    }
}
