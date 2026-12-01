package net.millida.launcher.core.news

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import net.millida.launcher.core.http.Downloader
import net.millida.launcher.core.mojang.MojangJson
import java.net.URI
import java.net.URISyntaxException

data class McNewsItem(val id: String, val title: String, val text: String, val date: String, val image: String?, val link: String?)

/**
 * Minecraft news from Mojang's own launcher feed (desktop mcnews.rs): Java
 * entries only, newest first, at most twelve; an article opens only over https.
 * The feed is read at most once in three hours per run.
 */
class McNews(private val downloader: Downloader) {
    @Volatile
    private var cached: Pair<Long, List<McNewsItem>>? = null

    suspend fun load(now: Long = System.currentTimeMillis()): List<McNewsItem> {
        cached?.takeIf { now - it.first < FRESH_MS }?.let { return it.second }
        val items = parse(MojangJson.parseToJsonElement(downloader.text(FEED)))
        cached = now to items
        return items
    }

    companion object {
        const val FEED = "https://launchercontent.mojang.com/v2/news.json"
        private const val CONTENT_BASE = "https://launchercontent.mojang.com"
        private const val FRESH_MS = 3 * 3600 * 1000L
        private const val MAX_ITEMS = 12

        fun parse(doc: JsonElement): List<McNewsItem> {
            val entries = ((doc as? JsonObject)?.get("entries") as? JsonArray).orEmpty()
            return entries.mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                val types = (row["newsType"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                if (types != null && "Java" !in types) return@mapNotNull null
                val title = row.text("title")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val image = (row["newsPageImage"] as? JsonObject)?.text("url") ?: (row["playPageImage"] as? JsonObject)?.text("url")
                McNewsItem(
                    id = row.text("id") ?: title,
                    title = title,
                    text = row.text("text")?.trim().orEmpty(),
                    date = row.text("date").orEmpty(),
                    image = image?.let { if (it.startsWith("/")) https(CONTENT_BASE + it) else https(it) },
                    link = row.text("readMoreLink")?.let(::https),
                )
            }.sortedByDescending { it.date }.take(MAX_ITEMS)
        }

        private fun https(raw: String): String? = try {
            raw.takeIf { URI(it).scheme == "https" && URI(it).host != null }
        } catch (broken: URISyntaxException) {
            null
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    }
}
