package net.millida.launcher.core.milli

import kotlinx.serialization.Serializable

/*
 * Milli, the chat pack builder: the shapes of `/catalog/milli/...` as the desktop
 * reads them (src/lib/milli.ts; the backend's milli/CONTRACT.md). Every field
 * has a default: an older service, or a newer one, must not break the chat.
 */

@Serializable
data class MilliCounter(val used: Int = 0, val limit: Int = 0, val remaining: Int = 0, val resetAt: String = "")

@Serializable
data class MilliFeatures(val extras: Boolean = false, val server: Boolean = false, val enhanced: Boolean? = null)

@Serializable
data class MilliStatus(
    val enabled: Boolean = false,
    val blocked: Boolean = false,
    val plus: Boolean = false,
    /** free / plus / diamond / qa; production may send only `plus`. */
    val tier: String? = null,
    val day: MilliCounter = MilliCounter(),
    val month: MilliCounter = MilliCounter(),
    /** Bought requests left; spent only after the day and month counters run out. */
    val credits: Int = 0,
    val features: MilliFeatures = MilliFeatures(),
) {
    /** Requests left right now: the smaller of the day and the month, plus the bought ones. */
    val left: Int get() = maxOf(0, minOf(day.remaining, month.remaining)) + maxOf(0, credits)

    val diamond: Boolean get() = tier == "diamond"
}

@Serializable
data class MilliItem(
    val projectId: String = "",
    val slug: String = "",
    val title: String = "",
    val icon: String? = null,
    val why: String = "",
    val base: Boolean = false,
    val description: String? = null,
    /** A short Russian description, up to 90 characters. */
    val descriptionRu: String? = null,
    /** The exact Modrinth version the server chose (proven by a launch or repaired): it is installed, not the latest. */
    val versionId: String? = null,
    val version: String? = null,
    /** proven — this version reached the menu already; risky — a known problem, see [riskNote]. */
    val risk: String? = null,
    val riskNote: String? = null,
    val cat: String? = null,
    /** Who put it in: milli, user, auto (a dependency), base (the loader's). */
    val by: String? = null,
    val pinned: Boolean = false,
    val heavy: Boolean = false,
    val preview: String? = null,
    val url: String? = null,
)

@Serializable
data class MilliExcluded(val slug: String = "", val title: String = "", val reason: String = "", val detail: String = "")

@Serializable
data class MilliCounts(val mods: Int = 0, val resourcepacks: Int = 0, val shaders: Int = 0)

@Serializable
data class MilliCompat(val proven: Int = 0, val unknown: Int = 0, val risky: Int = 0, val risk: String = "", val queued: Boolean = false)

@Serializable
data class MilliLocked(val extras: Boolean = false)

@Serializable
data class MilliSetupLine(val key: String = "", val ru: String = "", val value: String = "")

@Serializable
data class MilliSetup(val profile: String = "", val lines: List<MilliSetupLine> = emptyList())

@Serializable
data class MilliCheckItem(val key: String = "", val ru: String = "", val ok: Boolean = true, val note: String? = null)

@Serializable
data class MilliCheck(val ok: Boolean = true, val issues: Int = 0, val items: List<MilliCheckItem> = emptyList())

@Serializable
data class MilliRepair(val buildId: String = "", val note: String = "")

@Serializable
data class MilliPack(
    val buildId: String = "",
    val title: String = "",
    val mcVersion: String = "",
    val loader: String = "",
    val mods: List<MilliItem> = emptyList(),
    val resourcepacks: List<MilliItem> = emptyList(),
    val shaders: List<MilliItem> = emptyList(),
    /** Iris or Oculus: installed only together with a chosen shader. */
    val shaderLoader: MilliItem? = null,
    val excluded: List<MilliExcluded> = emptyList(),
    val notes: String = "",
    val locked: MilliLocked = MilliLocked(),
    /** true — this set reached the main menu; false — it crashed; absent — not checked. */
    val verified: Boolean? = null,
    val compat: MilliCompat? = null,
    val repair: MilliRepair? = null,
    val chain: String? = null,
    val rev: Int = 0,
    val size: Int = 0,
    /** In the history only the head and [counts] come; the full pack is GET /packs/:buildId. */
    val stub: Boolean = false,
    val counts: MilliCounts? = null,
    val setup: MilliSetup? = null,
    val check: MilliCheck? = null,
) {
    val total: Int get() = mods.size + resourcepacks.size + shaders.size
}

@Serializable
data class MilliPlanMod(val title: String = "", val icon: String? = null, val projectId: String? = null, val slug: String? = null)

@Serializable
data class MilliPlanCounts(val mods: Int = 0, val rp: Int = 0, val shaders: Int = 0)

/** The plan before the build: «Принять / Ещё хочу / Поменяй». */
@Serializable
data class MilliPlanCard(
    val title: String = "",
    val themes: List<String> = emptyList(),
    val avoid: List<String> = emptyList(),
    val size: Int = 0,
    val mc: String? = null,
    val loader: String? = null,
    val mods: List<MilliPlanMod> = emptyList(),
    val shaders: String? = null,
    val rp: String? = null,
    val mcPick: String? = null,
    val loaderPick: String? = null,
    val counts: MilliPlanCounts? = null,
)

/** Resource packs or shaders to choose from: a tap puts one into the build. */
@Serializable
data class MilliLooks(val kind: String = "", val key: String = "", val label: String = "", val items: List<MilliItem> = emptyList())

@Serializable
data class MilliMessage(
    val id: String = "",
    val role: String = "",
    val text: String = "",
    val createdAt: String = "",
    val pack: MilliPack? = null,
    val suggestions: List<String> = emptyList(),
    /** `size` — Milli asks how many mods to take (no model call, nothing charged). */
    val ask: String? = null,
    val plan: MilliPlanCard? = null,
    val looks: MilliLooks? = null,
) {
    val mine: Boolean get() = role == "user"

    /** The server's size question; an older server marks it only by its first words. */
    val asksSize: Boolean get() = role == "assistant" && pack == null && (ask == "size" || text.startsWith(SIZE_ASK))

    companion object {
        const val SIZE_ASK = "Сколько модов взять?"
    }
}

@Serializable
data class MilliSessionHead(val id: String = "", val title: String = "", val updatedAt: String = "")

@Serializable
data class MilliSession(
    val id: String = "",
    val title: String = "",
    val updatedAt: String = "",
    val messages: List<MilliMessage> = emptyList(),
    /** buildId of this chat's current revision. */
    val head: String? = null,
)

@Serializable
data class MilliSessions(val items: List<MilliSessionHead> = emptyList())

@Serializable
data class MilliGreetingChip(val label: String = "", val text: String? = null, val sessionId: String? = null)

@Serializable
data class MilliGreeting(
    val text: String = "",
    val suggestions: List<String> = emptyList(),
    val chips: List<MilliGreetingChip> = emptyList(),
    val known: Boolean? = null,
)

@Serializable
data class MilliReply(val sessionId: String = "", val user: MilliMessage = MilliMessage(), val reply: MilliMessage = MilliMessage(), val status: MilliStatus? = null)

@Serializable
data class MilliInstallAnswer(
    val code: String = "",
    val url: String = "",
    val deeplink: String = "",
    val files: Int = 0,
    val mcVersion: String = "",
    val loader: String = "",
    val skipped: List<String> = emptyList(),
)

@Serializable
data class MilliCreditPack(val code: String = "", val requests: Int = 0, val rubies: Long = 0)

@Serializable
data class MilliCreditOffer(val credits: Int = 0, val rubies: Long = 0, val packs: List<MilliCreditPack> = emptyList())

@Serializable
data class MilliCreditsBought(val credits: Int = 0, val rubies: Long = 0, val bought: Int = 0)

@Serializable
data class MilliProgressEvent(
    val seq: Int = 0,
    val key: String = "",
    val labelRu: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val found: Int? = null,
    val checked: Int? = null,
)

@Serializable
data class MilliProgress(val running: Boolean = false, val events: List<MilliProgressEvent> = emptyList())

@Serializable
data class MilliCancelAnswer(val ok: Boolean = false, val cancelled: String? = null)

/** The player's phone, sent with a message so the graphics lines fit it. */
data class MilliPc(val ramMb: Int, val cores: Int = 0, val gpu: String = "")
