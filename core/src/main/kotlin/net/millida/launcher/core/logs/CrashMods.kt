package net.millida.launcher.core.logs

import net.millida.launcher.core.content.ModCompat

/**
 * The mod a failed start names in its own log, so the player can switch it off with one
 * button. Two cases cover most of the mod crashes of 27-30.11.2026 (1 057 starts, 334 players):
 * the loader's "Incompatible mods found!" list and a Mixin that could not be applied.
 *
 * The log is whatever the game and its mods print: a line is read alone and only while it is
 * short, and a name found here only becomes a switch-off once it matches a jar in the mods folder.
 */
object CrashMods {

    /** [id] is the mod id the loader printed; [kind] and [other] feed [ModCompat.Problem.text]. */
    data class Culprit(val id: String, val name: String, val kind: ModCompat.Kind, val other: String, val missingOnly: Boolean = false) {
        fun text(): String = ModCompat.Problem(kind, name, other, emptyList()).text()
    }

    private const val LINE_MAX = 600
    private const val SHOWN_MAX = 3
    private const val ID = """[a-z][a-z0-9_.-]{0,63}"""

    private val REQUIRES = Regex("""Mod '(.{1,80}?)' \(($ID)\) \S+ requires (.+)""")
    private val CONFLICT = Regex("""Mod '(.{1,80}?)' \(($ID)\) \S+ (?:is incompatible with|conflicts with|breaks) .*?'(.{1,80}?)' \(($ID)\)""")
    private val OF_MOD = Regex("""of (?:mod )?(?:'(.{1,80}?)' \(($ID)\)|($ID)),""")
    private val MIXIN_FROM = Regex("""(?:Mixin apply for mod ($ID) failed|from mod ($ID)\s*-)""")
    private val MIXIN_CONFIG = Regex("""\b($ID)\.mixins\.json""")

    /** Ids that are the game, the loader or its libraries: never a mod the player can switch off. */
    private val PLATFORM = setOf(
        "minecraft", "java", "fabricloader", "fabric-loader", "fabric", "fabric-api", "quilt_loader", "quilt_base",
        "forge", "neoforge", "fml", "mixin", "mixinextras", "mixins", "default", "mod",
    )

    fun find(log: String): List<Culprit> {
        val lines = log.lineSequence().filter { it.length <= LINE_MAX }.toList()
        val found = LinkedHashMap<String, Culprit>()
        if (lines.any { "Incompatible mods found!" in it || "Some of your mods are incompatible" in it }) {
            lines.forEach { line -> fromLoader(line)?.let { found.putIfAbsent(it.id, it) } }
        }
        if (found.isEmpty() && lines.any { "Mixin" in it }) fromMixin(lines).forEach { found.putIfAbsent(it.id, it) }
        return found.values.filter { it.id !in PLATFORM }.take(SHOWN_MAX)
    }

    private fun fromLoader(line: String): Culprit? {
        CONFLICT.find(line)?.let { m ->
            return Culprit(m.groupValues[2], m.groupValues[1], ModCompat.Kind.BREAKS, m.groupValues[3])
        }
        val m = REQUIRES.find(line) ?: return null
        val (name, id, rest) = m.destructured
        val dependency = OF_MOD.find(rest)?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }.orEmpty()
        return when {
            "'Minecraft'" in rest || "of minecraft" in rest -> Culprit(id, name, ModCompat.Kind.GAME, "")
            "which is missing" in rest -> Culprit(id, name, ModCompat.Kind.DEPENDENCY, dependency, missingOnly = true)
            else -> Culprit(id, name, ModCompat.Kind.DEPENDENCY, dependency)
        }
    }

    private fun fromMixin(lines: List<String>): List<Culprit> {
        val direct = lines.flatMap { line -> MIXIN_FROM.findAll(line).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList() }
        val ids = direct.ifEmpty {
            lines.filter { "mixin" in it.lowercase() && ("fail" in it.lowercase() || "injection" in it.lowercase()) }
                .flatMap { line -> MIXIN_CONFIG.findAll(line).map { it.groupValues[1] }.toList() }
        }
        return ids.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
            .map { Culprit(it.key, it.key, ModCompat.Kind.GAME, "") }
    }
}
