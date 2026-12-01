package net.millida.launcher.core.rubies

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.account.Unauthorized
import net.millida.launcher.core.friends.FriendsErrors
import net.millida.launcher.core.i18n.tr
import java.io.IOException

/** Письмо эльфам (01.12–25.12, одно на аккаунт): «Хорошим» или «Плохишом» и до трёх вещей в «Хочу». */
enum class ElfMood(val wire: String) { GOOD("good"), NAUGHTY("naughty") }

/** Что уже ушло: настроение, пожелания и ответ эльфов. Вещь может не прийти — тогда только текст. */
data class ElfSent(val mood: ElfMood, val wishes: List<String>, val item: RubyItem?)

/** `GET /launcher/elf-letter`: открыто ли письмо, до какого срока и отправлено ли уже. */
data class ElfLetter(val open: Boolean, val endsAt: String, val sent: ElfSent?)

/** Ответ на отправку: вещь-ответ эльфов и «Хочу» после записи пожеланий. */
data class ElfSendResult(val item: RubyItem?, val wishlist: List<String>)

/** Отказ службы по письму; текст уже по-русски, его можно показать как есть. */
open class ElfLetterError(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 409 ALREADY_SENT: письмо уже ушло. */
class ElfLetterSent : ElfLetterError(tr("Письмо уже отправлено"))

/** 409 CLOSED: окно закрыто. */
class ElfLetterClosed : ElfLetterError(tr("Почта эльфов закрыта"))

object ElfLetters {

    /** Сколько вещей можно загадать под ёлку. */
    const val WISHES_MAX = 3

    /**
     * Служба отдаёт 409 с кодом и русской фразой. Ядро шлёт вебвью только текст ошибки, поэтому
     * узнаём отказ по фразе (и по коду, если он когда-нибудь придёт текстом).
     */
    fun conflictOf(message: String?): ElfLetterError? {
        val text = message.orEmpty()
        return when {
            ALREADY.containsMatchIn(text) -> ElfLetterSent()
            CLOSED.containsMatchIn(text) -> ElfLetterClosed()
            else -> null
        }
    }

    fun read(body: JsonObject): ElfLetter {
        val sent = (body["sent"] as? JsonObject)?.let { raw ->
            ElfSent(
                mood = moodOf(raw.text("mood")) ?: ElfMood.GOOD,
                wishes = raw.strings("wishes"),
                item = (raw["item"] as? JsonObject)?.let { itemOf(it) },
            )
        }
        return ElfLetter(open = body.flag("open"), endsAt = body.text("endsAt"), sent = sent)
    }

    fun readSend(body: JsonObject): ElfSendResult = ElfSendResult(
        item = (body["item"] as? JsonObject)?.let { itemOf(it) },
        wishlist = body.strings("wishlist"),
    )

    /** Вещь из ответа службы: код, имя, слот, редкость и картинка; пустая картинка — null. */
    fun itemOf(raw: JsonObject): RubyItem? {
        val code = raw.text("code")
        if (code.isEmpty()) return null
        return RubyItem(
            code = code,
            name = raw.text("name"),
            slot = raw.text("slot"),
            rarity = raw.text("rarity"),
            preview = raw.text("preview").ifEmpty { null },
        )
    }

    private fun moodOf(raw: String): ElfMood? = ElfMood.entries.firstOrNull { it.wire == raw }

    private val ALREADY = Regex("письмо уже отправлено|\\bALREADY_SENT\\b", RegexOption.IGNORE_CASE)
    private val CLOSED = Regex("почта эльфов закрыта|\\bCLOSED\\b", RegexOption.IGNORE_CASE)

    private fun JsonObject.strings(key: String): List<String> =
        ((this[key] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { element ->
            (element as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.ifEmpty { null }
        }

    private fun JsonObject.text(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull || value !is JsonPrimitive) return ""
        return value.content
    }

    private fun JsonObject.flag(key: String): Boolean = text(key).toBooleanStrictOrNull() ?: false
}

/** Письмо эльфам: чтение и отправка тем же токеном, что и остальной магазин. */
class ElfLetterClient(private val auth: MillidaAuth) {

    suspend fun letter(): ElfLetter = guarded(tr("Письмо сейчас не открыть")) {
        ElfLetters.read(auth.authorized(PATH, "GET", null))
    }

    /** Больше [ElfLetters.WISHES_MAX] пожеланий не уходит: лишние отбрасываются здесь же. */
    suspend fun send(mood: ElfMood, wishes: List<String>): ElfSendResult = guarded(tr("Письмо не ушло, попробуй ещё раз")) {
        val payload = buildJsonObject {
            put("mood", mood.wire)
            put("wishes", JsonArray(wishes.filter { it.isNotBlank() }.distinct().take(ElfLetters.WISHES_MAX).map { JsonPrimitive(it) }))
        }
        ElfLetters.readSend(auth.authorized(PATH, "POST", payload))
    }

    private inline fun <T> guarded(fallback: String, block: () -> T): T = try {
        block()
    } catch (known: ElfLetterError) {
        throw known
    } catch (expired: Unauthorized) {
        throw expired
    } catch (unreadable: SerializationException) {
        throw ElfLetterError(fallback, unreadable)
    } catch (error: IOException) {
        ElfLetters.conflictOf(error.message)?.let { throw it }
        throw ElfLetterError(FriendsErrors.text(error, fallback), error)
    }

    private companion object {
        const val PATH = "/launcher/elf-letter"
    }
}
