package net.millida.launcher.core.logs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import net.millida.launcher.core.http.Downloader
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.mojang.MojangJson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException

/**
 * «Ссылка на журнал» (desktop sharelog.rs): the log goes to logs.millida.net and
 * a public link comes back, so support reads it without a file. What could name
 * the player goes first: tokens, session ids, addresses, the storage path.
 */
class LogShare(private val client: OkHttpClient = Downloader.shared(), private val endpoint: String = ENDPOINT) {

    suspend fun share(text: String): String = withContext(Dispatchers.IO) {
        val content = redact(tail(text))
        if (content.isBlank()) throw IOException(tr("Лог пустой"))
        val body = buildJsonObject {
            put("content", content)
            put("source", SOURCE)
        }.toString().toRequestBody(JSON)
        client.newCall(Request.Builder().url(endpoint).post(body).build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (response.code == 429) throw IOException(tr("Слишком часто — попробуй позже"))
            val json = runCatching { MojangJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            if (!response.isSuccessful) throw IOException(json?.let(::rejection) ?: tr("logs.millida.net отклонил лог"))
            json?.let(::shareUrl) ?: throw IOException(tr("logs.millida.net отклонил лог"))
        }
    }

    companion object {
        const val ENDPOINT = "https://logs.millida.net/v2/logs"
        private const val HOST = "logs.millida.net"
        private const val SOURCE = "millida-launcher"
        const val MAX_CHARS = 1_900_000
        private val JSON = "application/json; charset=utf-8".toMediaType()

        private val IPV4 = Regex("""(?<![\d.])(?:\d{1,3}\.){3}\d{1,3}(?![\d.])""")
        private val SECRETS = Regex("""(Session ID is |accessToken=|access_token=|--accessToken[ =])\S+""")
        private val STORAGE = Regex("""/storage/emulated/\d+|/data/user/\d+/[\w.]+""")

        /** The end of a long log: the crash is at the end, and the service takes up to ~1.9 MB. */
        fun tail(text: String): String = text.replace("\u0000", "").let { if (it.length > MAX_CHARS) it.takeLast(MAX_CHARS) else it }

        fun redact(text: String): String = text
            .replace(SECRETS) { it.groupValues[1] + "<hidden>" }
            .replace(STORAGE, "~")
            .replace(IPV4) { match -> if (match.value.startsWith("127.") || match.value == "0.0.0.0") match.value else "x.x.x.x" }

        /** Only our own https host is a link worth handing to the player. */
        fun shareUrl(body: JsonObject): String? {
            val raw = (body["url"] as? JsonPrimitive)?.contentOrNull ?: return null
            val uri = try {
                URI(raw)
            } catch (broken: URISyntaxException) {
                return null
            }
            return raw.takeIf { uri.scheme == "https" && uri.host == HOST && uri.port == -1 && uri.rawUserInfo == null }
        }

        private fun rejection(body: JsonObject): String? = when (val message = body["message"]) {
            is JsonPrimitive -> message.contentOrNull?.trim()
            is JsonArray -> message.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }.joinToString("; ")
            else -> null
        }?.takeIf { it.isNotEmpty() }
    }
}
