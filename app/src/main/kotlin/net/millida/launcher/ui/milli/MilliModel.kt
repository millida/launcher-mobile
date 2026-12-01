package net.millida.launcher.ui.milli

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.millida.launcher.Container
import net.millida.launcher.Prefs
import net.millida.launcher.core.catalog.AiBuilder
import net.millida.launcher.core.catalog.AiInstall
import net.millida.launcher.core.catalog.AiMod
import net.millida.launcher.core.catalog.AiPlan
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.loader.LoaderKind
import net.millida.launcher.core.milli.Milli
import net.millida.launcher.core.milli.MilliClient
import net.millida.launcher.core.milli.MilliCreditOffer
import net.millida.launcher.core.milli.MilliError
import net.millida.launcher.core.milli.MilliErrorKind
import net.millida.launcher.core.milli.MilliGreeting
import net.millida.launcher.core.milli.MilliItem
import net.millida.launcher.core.milli.MilliMessage
import net.millida.launcher.core.milli.MilliOp
import net.millida.launcher.core.milli.MilliPack
import net.millida.launcher.core.milli.MilliPc
import net.millida.launcher.core.milli.MilliReply
import net.millida.launcher.core.milli.MilliSessionHead
import net.millida.launcher.core.milli.MilliStatus
import net.millida.launcher.core.packs.PhoneFit
import net.millida.launcher.core.rubies.freshRequestId
import net.millida.launcher.ui.catalog.AiBuilderModel
import net.millida.launcher.ui.catalog.MillidaShelfHost

data class MilliState(
    val open: Boolean = false,
    val status: MilliStatus? = null,
    val greeting: MilliGreeting? = null,
    val sessionId: String? = null,
    val messages: List<MilliMessage> = emptyList(),
    /** The pack the card shows; bench ticks change [off], not this list, so an unticked project can come back. */
    val head: MilliPack? = null,
    /** The newest revision on the server (after bench clicks): the next turn builds on it. */
    val headId: String? = null,
    val draft: String = "",
    val sending: Boolean = false,
    /** The running turn's stage, «Ищу моды · 12/40». */
    val stage: String? = null,
    val error: MilliError? = null,
    /** The text of the turn that failed, for «Повторить». */
    val failedText: String? = null,
    val sessions: List<MilliSessionHead>? = null,
    val historyOpen: Boolean = false,
    /** Unticked projects of the head pack. */
    val off: Set<String> = emptySet(),
    val benchBusy: Boolean = false,
    val credits: MilliCreditOffer? = null,
    val creditsOpen: Boolean = false,
    val buying: Boolean = false,
    /** The share code of the last installed pack («Код для друзей»). */
    val shareCode: String? = null,
) {
    val left: Int? get() = status?.left

    /** An empty counter disables sending; the counter says why. */
    val out: MilliError? get() = Milli.out(status)

    val canSend: Boolean get() = !sending && out == null && status?.enabled != false && status?.blocked != true
}

/**
 * Milli on the phone (desktop state/milli.ts): the chat, the size question,
 * the plan, the pack card with its bench, history, limits and credits. The
 * doctor and the action cards that change files on a PC are not here.
 */
class MilliModel(
    private val container: Container,
    private val scope: CoroutineScope,
    private val installer: AiBuilderModel,
    private val host: MillidaShelfHost,
    private val prefs: Prefs,
) {
    private val mutable = MutableStateFlow(MilliState())
    val state: StateFlow<MilliState> = mutable.asStateFlow()

    private val client = MilliClient(container.millidaAuth)

    /** The purchase key per credit pack, kept until that purchase succeeds. */
    private val creditKeys = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var turn: Job? = null
    private var poll: Job? = null

    /** Opens the chat; [text] lands in the input (a crash, a preset from «Новая сборка»), never sent by itself. */
    fun open(text: String? = null) {
        mutable.update { it.copy(open = true, draft = text?.take(MilliClient.TEXT_MAX) ?: it.draft) }
        if (!host.signedIn) return
        refreshStatus()
        if (mutable.value.messages.isEmpty() && mutable.value.greeting == null) loadGreeting()
    }

    fun close() = mutable.update { it.copy(open = false, historyOpen = false, creditsOpen = false) }

    fun setDraft(text: String) = mutable.update { it.copy(draft = text.take(MilliClient.TEXT_MAX)) }

    fun newChat() {
        stop(silent = true)
        mutable.update { MilliState(open = true, status = it.status, greeting = it.greeting) }
        loadGreeting()
    }

    fun send(text: String = mutable.value.draft, accept: Boolean = false, size: Int? = null) {
        val clean = text.trim()
        val current = mutable.value
        if ((clean.isEmpty() && !accept) || current.sending) return
        if (!host.signedIn) {
            host.signIn()
            return
        }
        if (current.out != null) {
            mutable.update { it.copy(error = it.out) }
            return
        }
        val saved = prefs.milliSize.takeIf { it > 0 }
        val pickedSize = size ?: saved
        val pending = MilliMessage(id = "pending", role = "user", text = clean)
        mutable.update {
            it.copy(
                draft = "",
                sending = true,
                stage = null,
                error = null,
                failedText = null,
                messages = if (clean.isEmpty()) it.messages else it.messages + pending,
            )
        }
        turn = scope.launch {
            startPolling()
            try {
                val reply = sendWithRetry(clean, accept, pickedSize, sizeSaved = size == null && saved != null)
                mutable.update { s ->
                    val kept = s.messages.filterNot { it.id == "pending" }
                    s.copy(
                        sessionId = reply.sessionId.ifBlank { s.sessionId },
                        messages = kept + listOfNotNull(reply.user.takeIf { it.text.isNotBlank() }, reply.reply),
                        status = reply.status ?: s.status,
                        head = reply.reply.pack?.takeIf { !it.stub } ?: s.head,
                        headId = reply.reply.pack?.buildId ?: s.headId,
                        off = if (reply.reply.pack != null) emptySet() else s.off,
                        sending = false,
                        stage = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                mutable.update { s -> s.copy(sending = false, stage = null, messages = s.messages.filterNot { it.id == "pending" }) }
                throw cancelled
            } catch (error: Throwable) {
                val status = try {
                    withContext(Dispatchers.IO) { client.status() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (ignored: Exception) {
                    null
                }
                mutable.update { s ->
                    s.copy(
                        sending = false,
                        stage = null,
                        status = status ?: s.status,
                        error = Milli.refine(Milli.error(error), status),
                        failedText = clean,
                        messages = s.messages.filterNot { it.id == "pending" },
                    )
                }
                if (Milli.error(error).kind == MilliErrorKind.AUTH) host.signIn()
            } finally {
                poll?.cancel()
            }
        }
    }

    /** «Повторить» the failed turn. */
    fun retry() {
        val text = mutable.value.failedText ?: return
        send(text)
    }

    /** «Стоп»: the turn is not saved, the attempt comes back and the text returns to the input. */
    fun stop(silent: Boolean = false) {
        val current = mutable.value
        if (!current.sending) return
        val text = current.messages.lastOrNull { it.id == "pending" }?.text.orEmpty()
        turn?.cancel()
        poll?.cancel()
        mutable.update { it.copy(sending = false, stage = null, draft = if (silent) it.draft else text) }
        val session = current.sessionId
        scope.launch {
            try {
                withContext(Dispatchers.IO) { client.cancel(session) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (ignored: Exception) {
                // The turn is gone on our side either way.
            }
            refreshStatus()
        }
    }

    /** «Сколько модов взять?»: the answer goes as the next turn and is remembered for the next builds. */
    fun pickSize(size: Int) {
        val clean = size.coerceIn(Milli.SIZE_MIN, Milli.SIZE_MAX)
        prefs.milliSize = clean
        send(tr("≈{n} модов", clean), size = clean)
    }

    /** The plan's «Принять»: the server builds by the plan it keeps; nothing to type. */
    fun acceptPlan() = send("", accept = true)

    fun openHistory() {
        mutable.update { it.copy(historyOpen = true) }
        scope.launch {
            val list = attempt { client.sessions() }
            mutable.update { it.copy(sessions = list ?: it.sessions ?: emptyList()) }
        }
    }

    fun closeHistory() = mutable.update { it.copy(historyOpen = false) }

    fun openSession(id: String) {
        stop(silent = true)
        mutable.update { it.copy(historyOpen = false, error = null) }
        scope.launch {
            try {
                val session = withContext(Dispatchers.IO) { client.session(id) }
                val headId = session.head ?: session.messages.lastOrNull { it.pack != null }?.pack?.buildId
                val head = headId?.let { attempt { client.pack(it) } }
                mutable.update {
                    it.copy(sessionId = session.id, messages = session.messages, head = head, headId = head?.buildId, off = emptySet(), shareCode = null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                mutable.update { it.copy(error = Milli.error(error)) }
            }
        }
    }

    /**
     * A bench tick: the project leaves the build or comes back as a new
     * revision on the server (no model call, nothing charged). Shown at once;
     * a refused click puts the tick back.
     */
    fun toggle(item: MilliItem, tab: String) {
        val current = mutable.value
        val revision = current.headId ?: current.head?.buildId ?: return
        if (item.slug in AiBuilder.LOCKED_SLUGS || current.benchBusy) return
        val removing = item.projectId !in current.off
        mutable.update { it.copy(off = if (removing) it.off + item.projectId else it.off - item.projectId, benchBusy = true) }
        scope.launch {
            try {
                val op = if (removing) MilliOp.remove(tab, item.projectId) else MilliOp.restore(tab, item.projectId)
                val next = withContext(Dispatchers.IO) { client.ops(revision, listOf(op)) }
                mutable.update { s -> s.copy(headId = next.buildId.ifBlank { s.headId }, benchBusy = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                // An older server without the bench: the tick stays local and only changes what is installed.
                mutable.update { it.copy(benchBusy = false) }
            }
        }
    }

    /** «Отменить»: one step back on the server's undo stack. */
    fun undo() {
        val revision = mutable.value.headId ?: mutable.value.head?.buildId ?: return
        if (mutable.value.benchBusy) return
        mutable.update { it.copy(benchBusy = true) }
        scope.launch {
            try {
                val back = withContext(Dispatchers.IO) { client.revert(revision) }
                mutable.update { it.copy(head = back, headId = back.buildId, off = emptySet(), benchBusy = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                mutable.update { it.copy(benchBusy = false) }
                host.notice(tr("Отменять нечего"), false)
            }
        }
    }

    /** Why this pack cannot go on the phone, or null when it can. */
    fun phoneBlock(pack: MilliPack): String? = try {
        PhoneFit.require(pack.loader, pack.mcVersion, pack.title)
        null
    } catch (blocked: Exception) {
        blocked.message
    }

    /** «Установить»: a new build with the chosen projects, each at the version Milli picked; then the share code. */
    fun install(pack: MilliPack, name: String) {
        val loader = LOADERS[pack.loader.lowercase()]
        if (loader == null || pack.mcVersion.isBlank()) {
            host.notice(tr("Милли не назвала версию или загрузчик — попроси собрать заново"), true)
            return
        }
        phoneBlock(pack)?.let {
            host.notice(it, true)
            return
        }
        val chosen = Milli.chosen(pack, mutable.value.off)
        if (chosen.empty) return
        val title = name.trim().ifEmpty { pack.title }.take(TITLE_MAX)
        val plan = AiPlan(
            title = title,
            mcVersion = pack.mcVersion,
            loader = loader,
            mods = chosen.mods.map(::mod),
            resourcepacks = chosen.resourcepacks.map(::mod),
            shaders = chosen.shaders.map(::mod),
        )
        installer.installPlan(plan, AiInstall(plan.mods, plan.resourcepacks, plan.shaders), title, from = "milli")
        val revision = mutable.value.headId ?: pack.buildId
        scope.launch {
            val answer = attempt { client.install(revision, title, chosen) }
            if (answer != null && answer.code.isNotBlank()) mutable.update { it.copy(shareCode = answer.code) }
        }
    }

    fun openCredits() {
        mutable.update { it.copy(creditsOpen = true) }
        scope.launch {
            val offer = attempt { client.creditOffer() }
            mutable.update { it.copy(credits = offer ?: it.credits) }
        }
    }

    fun closeCredits() = mutable.update { it.copy(creditsOpen = false) }

    /**
     * More requests for rubies. The pack's key lives until a purchase goes through, as with gifts:
     * a tap after a lost answer repeats the same purchase, and the service charges it once.
     */
    fun buyCredits(pack: String) {
        if (mutable.value.buying) return
        mutable.update { it.copy(buying = true) }
        val requestId = creditKeys.getOrPut(pack) { freshRequestId() }
        scope.launch {
            try {
                val bought = withContext(Dispatchers.IO) { client.buyCredits(pack, requestId) }
                creditKeys.remove(pack, requestId)
                mutable.update {
                    it.copy(
                        buying = false,
                        creditsOpen = false,
                        error = null,
                        credits = it.credits?.copy(credits = bought.credits, rubies = bought.rubies),
                        status = it.status?.copy(credits = bought.credits),
                    )
                }
                host.notice("+" + tr("{n} запросов", bought.bought), false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                mutable.update { it.copy(buying = false) }
                host.notice(host.errorText(error), true)
            }
        }
    }

    fun dismissError() = mutable.update { it.copy(error = null) }

    /** Signing out leaves nothing of the conversation behind. */
    fun signedOut() {
        stop(silent = true)
        mutable.value = MilliState(open = mutable.value.open)
    }

    private suspend fun sendWithRetry(text: String, accept: Boolean, size: Int?, sizeSaved: Boolean): MilliReply {
        // A turn is paid: the retries below repeat it under one key, so the service charges it once.
        val requestId = freshRequestId()
        var attempt = 0
        while (true) {
            try {
                val current = mutable.value
                return withContext(Dispatchers.IO) {
                    client.send(
                        text = text,
                        sessionId = current.sessionId,
                        requestId = requestId,
                        enhanced = false,
                        buildId = current.headId ?: current.head?.buildId,
                        size = size,
                        sizeSaved = sizeSaved,
                        pc = phone(),
                        accept = accept,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val kind = Milli.error(error).kind
                attempt += 1
                // A dropped connection or a busy model is tried again a few times before the player sees it.
                if (attempt >= SEND_TRIES || (kind != MilliErrorKind.FAILED && kind != MilliErrorKind.OFFLINE && kind != MilliErrorKind.BUSY)) throw error
                delay(RETRY_STEP_MS * attempt)
            }
        }
    }

    /** The running turn's stages, while it lasts; a failed poll waits and asks again. */
    private fun startPolling() {
        poll?.cancel()
        val session = mutable.value.sessionId ?: return
        poll = scope.launch {
            var after = 0
            while (isActive && mutable.value.sending) {
                val progress = attempt { client.progress(session, after) }
                if (progress == null) {
                    delay(POLL_PAUSE_MS)
                    continue
                }
                progress.events.lastOrNull()?.let { last ->
                    after = maxOf(after, progress.events.maxOf { it.seq })
                    val count = if (last.total > 0) " · ${last.done}/${last.total}" else ""
                    mutable.update { if (it.sending) it.copy(stage = last.labelRu + count) else it }
                }
                if (!progress.running && progress.events.isEmpty()) delay(POLL_PAUSE_MS)
            }
        }
    }

    private fun refreshStatus() {
        scope.launch {
            val status = attempt { client.status() } ?: return@launch
            mutable.update { it.copy(status = status) }
        }
    }

    private fun loadGreeting() {
        scope.launch {
            val greeting = attempt { client.greeting() } ?: return@launch
            mutable.update { it.copy(greeting = greeting) }
        }
    }

    private fun phone(): MilliPc? {
        val ram = PhoneFit.deviceTotalMb()
        return if (ram > 0) MilliPc(ramMb = ram, cores = Runtime.getRuntime().availableProcessors(), gpu = android.os.Build.HARDWARE.orEmpty()) else null
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        withContext(Dispatchers.IO) { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (ignored: Exception) {
        null
    }

    private fun mod(item: MilliItem) = AiMod(
        projectId = item.projectId,
        slug = item.slug,
        title = item.title,
        icon = item.icon,
        why = item.why,
        base = item.base,
        versionId = item.versionId?.takeIf { it.isNotBlank() },
    )

    companion object {
        private const val TITLE_MAX = 24
        private const val SEND_TRIES = 3
        private const val RETRY_STEP_MS = 1_200L
        private const val POLL_PAUSE_MS = 600L
        private val LOADERS = mapOf("fabric" to LoaderKind.FABRIC, "forge" to LoaderKind.FORGE, "neoforge" to LoaderKind.NEOFORGE, "quilt" to LoaderKind.QUILT)
    }
}
