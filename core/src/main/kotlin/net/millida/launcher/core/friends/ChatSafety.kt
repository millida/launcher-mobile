package net.millida.launcher.core.friends

/**
 * Chat safety (desktop chatProfanity.ts, chatSafety.ts). The list is narrow on
 * purpose: only words that are rude in any context, so «употреблять», «хлеб» or
 * «скипидар» stay untouched and a mask never hides an ordinary sentence.
 */
object ChatSafety {
    private val ROOTS = listOf(
        "хуй", "хуе", "хуя", "хули", "пизд", "пезд", "ебат", "ебал", "ебан", "ебну", "еблан", "ебуч", "ебл", "заеб", "наеб", "выеб",
        "съеб", "уеб", "долбоеб", "бля", "мудак", "мудил", "пидор", "пидар", "пидр", "гандон", "гондон", "шлюх", "залуп", "сука", "суки", "сучк",
    )
    private val LATIN = listOf("fuck", "shit", "bitch", "cunt", "nigger", "nigga", "faggot", "whore", "asshole", "motherf")

    /**
     * A root counts only where a word part begins: at the word's start or right after one of these
     * prefixes («нахуй», «распиздяй», «выблядок»). Found anywhere, «бля» hid «корабля» and «рубля»,
     * «ебат» hid «дебаты».
     */
    private val PREFIXES = listOf(
        "", "а", "в", "вз", "во", "вс", "вы", "въ", "до", "за", "из", "изъ", "ис", "на", "нах", "не", "недо", "ни",
        "о", "об", "обо", "объ", "от", "ото", "отъ", "пере", "по", "под", "подъ", "пре", "при", "про", "раз", "разъ",
        "рас", "с", "со", "съ", "у",
    )

    /** Words that contain a root but are not swearing. */
    private val SAFE = listOf("сукно", "сукон", "страхуй", "застрахуй", "хулиган", "небля", "употреб", "скипидар")

    private val LOOKALIKE = mapOf(
        'a' to 'а', 'e' to 'е', 'o' to 'о', 'p' to 'р', 'c' to 'с', 'x' to 'х', 'y' to 'у', 'k' to 'к', 'm' to 'м', 'h' to 'н', 'b' to 'в',
        't' to 'т', '0' to 'о', '3' to 'з', '@' to 'а',
    )
    private val WORD = Regex("[\\p{L}\\p{N}@]+")
    private val REPEAT = Regex("(.)\\1+")
    private val NOT_CYRILLIC = Regex("[^а-я]")
    private val NOT_LATIN = Regex("[^a-z]")
    private val BAN_PREFIXES = listOf("Аккаунт заблокирован", "Доступ к чатам ограничен")

    private fun fold(word: String): String {
        val out = StringBuilder()
        for (ch in word.lowercase().replace('ё', 'е')) out.append(LOOKALIKE[ch] ?: ch)
        return out.toString().replace(NOT_CYRILLIC, "").replace(REPEAT, "$1")
    }

    fun isProfane(word: String): Boolean {
        val lower = word.lowercase()
        if (SAFE.any { it in lower }) return false
        val latin = lower.replace(NOT_LATIN, "")
        if (latin.length >= 4 && LATIN.any { it in latin }) return true
        val folded = fold(word)
        if (folded.length < 3) return false
        return PREFIXES.any { prefix -> folded.startsWith(prefix) && ROOTS.any { folded.startsWith(it, prefix.length) } }
    }

    /** Keeps the first letter so the reader sees a word was there; the rest becomes asterisks. */
    fun mask(text: String): String = WORD.replace(text) { match ->
        val word = match.value
        if (isProfane(word)) word.substring(0, word.offsetByCodePoints(0, 1)) + "*".repeat(maxOf(2, word.codePointCount(0, word.length) - 1)) else word
    }

    /** A refusal because of a ban carries its term and reason from the server: shown as is instead of «try again». */
    fun banReason(error: Throwable): String? {
        val text = generateSequence(error) { it.cause }.mapNotNull { it.message }.firstOrNull { message -> BAN_PREFIXES.any { it in message } } ?: return null
        val at = BAN_PREFIXES.map { text.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return null
        return text.substring(at)
    }
}
