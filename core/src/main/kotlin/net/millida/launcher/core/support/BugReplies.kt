package net.millida.launcher.core.support

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import net.millida.launcher.core.i18n.tr

data class BugAck(val kind: String, val workaround: String?, val version: String?)

data class BugReply(val id: String, val version: String)

/**
 * Replies to bug reports (desktop bugReplies.ts): «known, we are fixing it»
 * right after sending, «fixed in version X, update» later. The words are the
 * launcher's own; only the version and the admin's advice come from the service.
 */
object BugReplies {
    private val VERSION = Regex("""^\d+(?:\.\d+){1,3}$""")
    private const val MAX_PER_START = 2

    fun text(ack: BugAck): String {
        val version = ack.version
        if (ack.kind == "fixed" && version != null && VERSION.matches(version)) return tr("Починили в версии {v} — обновись", version)
        val head = tr("Знаем об этой проблеме, чиним")
        val tip = ack.workaround?.trim().orEmpty()
        return if (tip.isEmpty()) head else "$head. $tip"
    }

    fun ack(raw: JsonElement?): BugAck? {
        val row = raw as? JsonObject ?: return null
        val kind = row.text("kind") ?: return null
        if (kind != "ack" && kind != "fixed") return null
        return BugAck(kind, row.text("workaround"), row.text("version"))
    }

    /** Fixed-notices with a real version, at most two per start so a backlog does not bury the screen. */
    fun pick(items: JsonElement?): List<BugReply> = (items as? JsonArray).orEmpty().mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        val id = row.text("id") ?: return@mapNotNull null
        val version = row.text("version")?.takeIf { VERSION.matches(it) } ?: return@mapNotNull null
        if (row.text("kind") != "fixed") null else BugReply(id, version)
    }.take(MAX_PER_START)

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
}
