package net.millida.launcher.core.rubies

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import net.millida.launcher.core.account.Unauthorized
import net.millida.launcher.core.mojang.MojangJson
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * The shop's «Подпишись на Telegram» and «Вступи в Discord» tasks, the
 * decisions without a screen (desktop `taskRules.ts`, reworked 26.10.2026:
 * «не видно, что происходит, выполнено ли задание»): which step the player is
 * on, what a check failure means, what to show.
 */
enum class TaskKind(val wire: String) { TELEGRAM("telegram"), DISCORD("discord") }

/**
 * LINK      — the account is not linked yet, «Привязать»;
 * LINK_WAIT — the link page is open, waiting for the player to come back;
 * JOIN      — linked, subscribing or joining is left;
 * CHECK     — the channel or server was opened, «Проверить» is left.
 */
enum class TaskStep(val fill: Int) { HIDDEN(0), LINK(0), LINK_WAIT(0), JOIN(1), CHECK(2) }

/** What the player opened: the service cannot know a link was followed. */
data class TaskOpened(val link: Boolean = false, val join: Boolean = false)

/**
 * MISS  — the subscription or membership is not seen (400): not done yet;
 * NET   — Telegram, Discord or the network did not answer: try again now;
 * TAKEN — this account already got the reward on another Millida profile (409);
 * LINK  — the Discord link page did not open;
 * AUTH  — the Millida sign-in expired: nothing to do with the subscription.
 */
enum class TaskFailure { MISS, NET, TAKEN, LINK, AUTH }

object SocialTasks {
    /** The bar: link, subscribe, check. */
    const val SEGMENTS = 3

    /** Opened steps survive leaving the shop and the game, but not forever: in half an hour the player may have changed their mind. */
    const val OPENED_TTL_MS = 30 * 60 * 1000L

    fun step(available: Boolean?, amount: Long?, claimed: Boolean?, linked: Boolean?, opened: TaskOpened): TaskStep = when {
        claimed == null || claimed -> TaskStep.HIDDEN
        available != true || (amount ?: 0) <= 0 -> TaskStep.HIDDEN
        linked != true -> if (opened.link) TaskStep.LINK_WAIT else TaskStep.LINK
        else -> if (opened.join) TaskStep.CHECK else TaskStep.JOIN
    }

    fun step(view: TelegramReward?, opened: TaskOpened): TaskStep = step(view?.available, view?.amount, view?.claimed, view?.linked, opened)

    fun step(view: DiscordReward?, opened: TaskOpened): TaskStep = step(view?.available, view?.amount, view?.claimed, view?.linked, opened)

    /** Rubies for every task still to do: the number in the block's head. */
    fun totalReward(telegram: TelegramReward?, discord: DiscordReward?): Long =
        (if (step(telegram, TaskOpened()) != TaskStep.HIDDEN) telegram?.amount ?: 0 else 0) +
            (if (step(discord, TaskOpened()) != TaskStep.HIDDEN) discord?.amount ?: 0 else 0)

    /** The service answers «Проверить» with text only; this folds it into what the tile can say. */
    fun claimFailure(error: Throwable): TaskFailure {
        if (generateSequence(error) { it.cause }.any { it is Unauthorized }) return TaskFailure.AUTH
        val raw = generateSequence(error) { it.cause }.mapNotNull { it.message }.joinToString(" ")
        if (TAKEN.containsMatchIn(raw)) return TaskFailure.TAKEN
        if (AUTH.containsMatchIn(raw)) return TaskFailure.AUTH
        val dropped = generateSequence(error) { it.cause }.any {
            it is InterruptedIOException || it is UnknownHostException || it is ConnectException || it is SSLException
        }
        if (dropped || NET.containsMatchIn(raw)) return TaskFailure.NET
        return TaskFailure.MISS
    }

    fun parseOpened(raw: String?, now: Long): Map<TaskKind, TaskOpened> {
        val none = TaskKind.entries.associateWith { TaskOpened() }
        if (raw.isNullOrBlank()) return none
        val saved = try {
            MojangJson.parseToJsonElement(raw) as? JsonObject
        } catch (broken: SerializationException) {
            null
        } ?: return none
        val at = (saved["at"] as? JsonPrimitive)?.longOrNull ?: return none
        if (now - at > OPENED_TTL_MS || now < at) return none
        val opened = saved["opened"] as? JsonObject ?: return none
        return TaskKind.entries.associateWith { kind ->
            val one = opened[kind.wire] as? JsonObject
            TaskOpened(
                link = (one?.get("link") as? JsonPrimitive)?.booleanOrNull == true,
                join = (one?.get("join") as? JsonPrimitive)?.booleanOrNull == true,
            )
        }
    }

    fun serializeOpened(opened: Map<TaskKind, TaskOpened>, now: Long): String = buildJsonObject {
        put("at", now)
        put(
            "opened",
            buildJsonObject {
                for ((kind, value) in opened) {
                    put(
                        kind.wire,
                        buildJsonObject {
                            put("link", value.link)
                            put("join", value.join)
                        },
                    )
                }
            },
        )
    }.toString()

    private val TAKEN = Regex("""\b409\b|уже получил""", RegexOption.IGNORE_CASE)
    private val AUTH = Regex("""\b40[13]\b|unauthorized|не авторизован|нет токена Millida""", RegexOption.IGNORE_CASE)
    private val NET = Regex("""ответил 5\d\d|\b50[234]\b|не ответил|timeout|timed out|нет соединения|нет сети""", RegexOption.IGNORE_CASE)
}
