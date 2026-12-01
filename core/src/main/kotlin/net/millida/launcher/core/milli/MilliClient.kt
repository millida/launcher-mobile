package net.millida.launcher.core.milli

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.account.RateLimited
import net.millida.launcher.core.account.Unauthorized
import net.millida.launcher.core.catalog.AiBuilder
import net.millida.launcher.core.catalog.AiExcluded
import net.millida.launcher.core.i18n.I18n
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.mojang.MojangJson
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * Milli's addresses, `/catalog/milli/...` (desktop src/lib/milli.ts). All of them
 * need the Millida sign-in; the session goes with [MillidaAuth]. Nothing
 * streams: a turn is one POST, its stages a separate long poll.
 */
class MilliClient(private val auth: MillidaAuth) {

    suspend fun status(): MilliStatus = get("/catalog/milli/status", MilliStatus.serializer())

    /** The empty chat's first line, from the player's memory; no model call, nothing charged. Null — the plain greeting. */
    suspend fun greeting(): MilliGreeting? = try {
        get(withLang("/catalog/milli/greeting"), MilliGreeting.serializer()).takeIf { it.text.isNotBlank() }?.let { raw ->
            raw.copy(
                text = raw.text.trim().take(GREETING_MAX),
                suggestions = raw.suggestions.filter { it.isNotBlank() }.take(4),
                chips = raw.chips.filter { it.label.isNotBlank() }.take(4),
            )
        }
    } catch (broken: SerializationException) {
        null
    }

    suspend fun sessions(): List<MilliSessionHead> = get("/catalog/milli/sessions", MilliSessions.serializer()).items

    suspend fun session(id: String): MilliSession = get("/catalog/milli/sessions/" + segment(id), MilliSession.serializer())

    /**
     * One turn. [buildId] is the revision the player sees, [size] the chosen
     * number of mods, [accept] the plan's «Принять». [requestId] is the turn's key:
     * a turn is paid, so every retry of it goes with the same one.
     */
    suspend fun send(
        text: String,
        sessionId: String?,
        requestId: String,
        enhanced: Boolean = false,
        buildId: String? = null,
        size: Int? = null,
        sizeSaved: Boolean = false,
        pc: MilliPc? = null,
        accept: Boolean = false,
    ): MilliReply {
        val payload = buildJsonObject {
            if (!sessionId.isNullOrBlank()) put("sessionId", sessionId)
            put("text", text.take(TEXT_MAX))
            put("client", CLIENT)
            put("requestId", requestId)
            if (enhanced) put("enhanced", true)
            if (!buildId.isNullOrBlank()) put("buildId", buildId)
            if (size != null && size > 0) {
                put("size", size)
                if (sizeSaved) put("sizeSaved", true)
            }
            if (pc != null && pc.ramMb > 0) {
                put(
                    "pc",
                    buildJsonObject {
                        put("ramMb", pc.ramMb)
                        if (pc.cores > 0) put("cores", pc.cores)
                        if (pc.gpu.isNotBlank()) put("gpu", pc.gpu.take(GPU_MAX))
                    },
                )
            }
            if (accept) put("action", "accept")
        }
        return post(withLang("/catalog/milli/messages"), payload, MilliReply.serializer(), TURN_TIMEOUT_MS)
    }

    /** «Стоп»: the running turn is not saved and the attempt comes back. An older API answers 404, which is fine. */
    suspend fun cancel(sessionId: String?): MilliCancelAnswer = try {
        post("/catalog/milli/messages/cancel", buildJsonObject { if (!sessionId.isNullOrBlank()) put("sessionId", sessionId) }, MilliCancelAnswer.serializer())
    } catch (old: IOException) {
        if (old is Unauthorized || !NOT_FOUND.containsMatchIn(old.message.orEmpty())) throw old
        MilliCancelAnswer()
    }

    /** The running turn's stages; the server holds the request up to 1.5 s. */
    suspend fun progress(sessionId: String, after: Int): MilliProgress =
        get("/catalog/milli/progress?sessionId=" + query(sessionId) + "&after=" + after, MilliProgress.serializer())

    suspend fun pack(buildId: String): MilliPack = get(packPath(buildId), MilliPack.serializer())

    /** The bench: removing or bringing back a project makes a new revision; no model call, nothing charged. */
    suspend fun ops(buildId: String, ops: List<MilliOp>): MilliPack {
        val payload = buildJsonObject { put("ops", buildJsonArray { ops.forEach { add(it.json()) } }) }
        return post(withLang(packPath(buildId) + "/ops"), payload, MilliPack.serializer())
    }

    /** «Отменить»: one step back on the server's undo stack, as a new revision. 409 milli_rev — nothing to undo. */
    suspend fun revert(buildId: String): MilliPack = post(withLang(packPath(buildId) + "/revert"), buildJsonObject { }, MilliPack.serializer())

    suspend fun looks(buildId: String, kind: String, key: String): MilliLooks {
        val payload = buildJsonObject {
            put("kind", kind)
            put("key", key)
        }
        return post(withLang(packPath(buildId) + "/looks"), payload, MilliLooks.serializer())
    }

    /** The share code of the chosen set; the install itself happens on the phone. */
    suspend fun install(buildId: String, name: String, chosen: MilliChosen): MilliInstallAnswer {
        val payload = buildJsonObject {
            put("name", name.trim().ifEmpty { "Milli" }.take(NAME_MAX))
            put("projectIds", buildJsonArray { chosen.mods.forEach { add(JsonPrimitive(it.projectId)) } })
            if (chosen.resourcepacks.isNotEmpty()) {
                put("resourcepackIds", buildJsonArray { chosen.resourcepacks.forEach { add(JsonPrimitive(it.projectId)) } })
            }
            if (chosen.shaders.isNotEmpty()) {
                put("shaderIds", buildJsonArray { chosen.shaders.forEach { add(JsonPrimitive(it.projectId)) } })
            }
        }
        return post(packPath(buildId) + "/install", payload, MilliInstallAnswer.serializer())
    }

    suspend fun creditOffer(): MilliCreditOffer = get("/catalog/milli/credits", MilliCreditOffer.serializer())

    /** [requestId] makes a repeated tap one purchase. */
    suspend fun buyCredits(pack: String, requestId: String): MilliCreditsBought {
        val payload = buildJsonObject {
            put("pack", pack)
            put("requestId", requestId)
        }
        return post("/catalog/milli/credits", payload, MilliCreditsBought.serializer())
    }

    private suspend fun <T> get(path: String, serializer: DeserializationStrategy<T>): T =
        decode(serializer, auth.authorizedElement(path, "GET", null))

    private suspend fun <T> post(path: String, payload: JsonObject, serializer: DeserializationStrategy<T>, timeoutMs: Long = 0L): T =
        decode(serializer, auth.authorizedElement(path, "POST", payload, timeoutMs))

    private fun <T> decode(serializer: DeserializationStrategy<T>, element: JsonElement): T = try {
        MojangJson.decodeFromJsonElement(serializer, element)
    } catch (unreadable: SerializationException) {
        throw IOException(tr("Милли не ответила"), unreadable)
    }

    private fun packPath(buildId: String) = "/catalog/milli/packs/" + segment(buildId)

    companion object {
        const val TEXT_MAX = 800
        const val CLIENT = "launcher"
        private const val NAME_MAX = 48
        private const val GPU_MAX = 160
        private const val GREETING_MAX = 200

        /** A turn may search, check versions and resolve dependencies: longer than an ordinary call. */
        private const val TURN_TIMEOUT_MS = 180_000L
        private val NOT_FOUND = Regex("""\b404\b|not found|cannot post""", RegexOption.IGNORE_CASE)

        fun withLang(path: String): String = path + (if ('?' in path) "&" else "?") + "lang=" + query(I18n.code)

        private fun query(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        private fun segment(value: String): String {
            val trimmed = value.trim()
            if (trimmed.isEmpty() || '/' in trimmed || ".." in trimmed) throw IOException(tr("Милли не ответила"))
            return query(trimmed)
        }
    }
}

/** A bench click: a project leaves the build or comes back. */
data class MilliOp(val op: String, val tab: String, val ref: String) {
    fun json(): JsonObject = buildJsonObject {
        put("op", op)
        put("tab", tab)
        put("ref", ref)
    }

    companion object {
        fun remove(tab: String, projectId: String) = MilliOp("remove", tab, projectId)

        fun restore(tab: String, projectId: String) = MilliOp("restore", tab, projectId)
    }
}

/** What the install takes: base mods first, a chosen shader brings its loader along. */
data class MilliChosen(val mods: List<MilliItem>, val resourcepacks: List<MilliItem>, val shaders: List<MilliItem>) {
    val empty: Boolean get() = mods.isEmpty() && resourcepacks.isEmpty() && shaders.isEmpty()
}

enum class MilliErrorKind { AUTH, LIMIT, BUSY, BLOCKED, OFF, PLUS, OFFLINE, FAILED }

data class MilliError(val kind: MilliErrorKind, val month: Boolean = false) {
    /** Whether the same request may simply be sent again. */
    val retry: Boolean get() = kind == MilliErrorKind.FAILED || kind == MilliErrorKind.OFFLINE || kind == MilliErrorKind.BUSY || kind == MilliErrorKind.OFF

    val text: String
        get() = when (kind) {
            MilliErrorKind.AUTH -> tr("Войди в аккаунт Millida")
            MilliErrorKind.LIMIT -> if (month) tr("Лимит на месяц") else tr("Лимит на сегодня")
            MilliErrorKind.BUSY -> tr("Милли ещё думает над прошлым")
            MilliErrorKind.BLOCKED -> tr("Милли тебе недоступна")
            MilliErrorKind.OFF -> tr("Милли отдыхает — скоро вернётся")
            MilliErrorKind.PLUS -> tr("Это в PLUS")
            MilliErrorKind.OFFLINE -> tr("Нет связи с Millida")
            MilliErrorKind.FAILED -> tr("Милли не ответила")
        }
}

object Milli {
    /**
     * A failed request in a kind the chat can explain. The service sends only
     * its `message` («milli_limit day», «Милли отдыхает»…), so codes, statuses
     * and words are all looked at; `/status` refines it afterwards.
     */
    fun error(error: Throwable): MilliError {
        val chain = generateSequence(error) { it.cause }.toList()
        if (chain.any { it is Unauthorized }) return MilliError(MilliErrorKind.AUTH)
        val low = chain.mapNotNull { it.message }.joinToString(" ").lowercase()
        val month = Regex("""\bmonth\b|месяц""").containsMatchIn(low)
        return when {
            "milli_limit" in low -> MilliError(MilliErrorKind.LIMIT, month)
            "milli_busy" in low -> MilliError(MilliErrorKind.BUSY)
            "milli_plus" in low -> MilliError(MilliErrorKind.PLUS)
            chain.any { it is UnknownHostException || it is ConnectException || it is InterruptedIOException } || OFFLINE.containsMatchIn(low) -> MilliError(MilliErrorKind.OFFLINE)
            chain.any { it is RateLimited } -> if ("думает" in low || "busy" in low) MilliError(MilliErrorKind.BUSY) else MilliError(MilliErrorKind.LIMIT, month)
            "лимит" in low || "limit" in low -> MilliError(MilliErrorKind.LIMIT, month)
            "думает" in low -> MilliError(MilliErrorKind.BUSY)
            "plus" in low && ("только" in low || "only" in low) -> MilliError(MilliErrorKind.PLUS)
            Regex("заблок|blocked|banned").containsMatchIn(low) -> MilliError(MilliErrorKind.BLOCKED)
            Regex("""\b503\b|отдыхает|disabled|выключ""").containsMatchIn(low) -> MilliError(MilliErrorKind.OFF)
            else -> MilliError(MilliErrorKind.FAILED)
        }
    }

    /** The status after a failure says more than its text: an empty counter is the limit card, a disabled Milli rests. */
    fun refine(error: MilliError, status: MilliStatus?): MilliError {
        if (status == null || error.kind == MilliErrorKind.AUTH || error.kind == MilliErrorKind.OFFLINE) return error
        if (!status.enabled) return MilliError(MilliErrorKind.OFF)
        if (status.blocked) return MilliError(MilliErrorKind.BLOCKED)
        out(status)?.let { return it }
        return if (error.kind == MilliErrorKind.LIMIT) MilliError(MilliErrorKind.FAILED) else error
    }

    /** An empty counter disables sending; the counter itself says why. */
    fun out(status: MilliStatus?): MilliError? {
        if (status == null || status.credits > 0) return null
        if (status.month.remaining <= 0) return MilliError(MilliErrorKind.LIMIT, month = true)
        return if (status.day.remaining <= 0) MilliError(MilliErrorKind.LIMIT) else null
    }

    /** «Улучшенная сборка» goes to the server only with PLUS. */
    fun enhancedOn(status: MilliStatus?, wanted: Boolean): Boolean = wanted && status?.plus == true && status.features.enhanced != false

    /**
     * What the install takes: what the player kept ticked, base ones always.
     * Base mods first (the loader's API before the mods that need it); the
     * shader loader joins when a shader is chosen and it is not among the mods.
     */
    fun chosen(pack: MilliPack, off: Set<String>): MilliChosen {
        val keep: (List<MilliItem>) -> List<MilliItem> = { list -> list.filter { it.slug in AiBuilder.LOCKED_SLUGS || it.projectId !in off } }
        val shaders = keep(pack.shaders)
        val mods = keep(pack.mods).sortedByDescending { it.base }.toMutableList()
        val loader = pack.shaderLoader
        if (shaders.isNotEmpty() && loader != null && mods.none { it.projectId == loader.projectId }) mods += loader
        return MilliChosen(mods, keep(pack.resourcepacks), shaders)
    }

    /** One line per project the server left out, so an expected mod is never silently missing. */
    fun excludedLines(pack: MilliPack): List<String> =
        AiBuilder.excludedLines(pack.excluded.map { AiExcluded(it.slug, it.title, it.reason, it.detail) })

    /** The text of the first message from «Новая сборка»: its version and loader in brackets. */
    fun withPreset(text: String, mc: String?, loader: String?): String {
        val tag = listOfNotNull(mc?.takeIf { it.isNotBlank() }, loader?.takeIf { it.isNotBlank() }?.let { LOADER_LABEL[it] ?: it }).joinToString(", ")
        return if (tag.isEmpty()) text else "${text.trim()} ($tag)".take(MilliClient.TEXT_MAX)
    }

    val LOADER_LABEL = mapOf("fabric" to "Fabric", "forge" to "Forge", "neoforge" to "NeoForge", "quilt" to "Quilt")

    /** Sizes offered by «Сколько модов взять?»: few, medium, many, huge. */
    val SIZES = listOf(25, 70, 150, 250)
    const val SIZE_MIN = 10
    const val SIZE_MAX = 400

    private val OFFLINE = Regex("нет связи|failed to connect|unable to resolve host|connection refused|connection reset|timed out|timeout")
}
