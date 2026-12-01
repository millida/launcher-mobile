package net.millida.launcher.core.profile

import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.i18n.trPlural
import net.millida.launcher.core.loader.LoaderKind

/**
 * The build's mod list for support, Discord or a friend (desktop modList.ts):
 * the game and loader versions on top, then «Название — версия», the disabled
 * ones in their own block. Names only: no paths, no nick, no file names.
 */
object ModList {
    private val EXT = Regex("""\.(jar|zip|litemod)(\.disabled)?$""", RegexOption.IGNORE_CASE)
    private val VERSION_TAIL = Regex("""[-_+ ]v?(mc)?\d+(\.\d+)+.*$""", RegexOption.IGNORE_CASE)
    private val SEPARATORS = Regex("[-_]+")
    private val SPACES = Regex("\\s+")

    /** An unrecognised file in human words: «dungeons-and-taverns-3.0.3.f.jar» → «Dungeons and taverns». */
    fun prettyFile(name: String): String {
        val bare = name.replace(EXT, "")
        val base = bare.replace(VERSION_TAIL, "").ifEmpty { bare }
        val words = base.replace(SEPARATORS, " ").replace(SPACES, " ").trim()
        return if (words.isEmpty()) name else words.replaceFirstChar { it.uppercase() }
    }

    fun title(file: ContentFile): String = file.title.ifBlank { prettyFile(file.name) }

    fun format(profile: Profile, mods: List<ContentFile>): String {
        val loader = if (profile.loader == LoaderKind.VANILLA) profile.loader.label else listOf(profile.loader.label, profile.loaderVersion).filter { it.isNotBlank() }.joinToString(" ")
        val sorted = mods.sortedBy { title(it).lowercase() }
        val on = sorted.filter { it.enabled }
        val off = sorted.filterNot { it.enabled }
        val count = if (on.isEmpty()) tr("модов нет") else "${on.size} " + trPlural(on.size.toLong(), tr("мод"), tr("мода"), tr("модов"))
        val out = mutableListOf("Minecraft ${profile.gameVersion} · $loader · $count")
        if (on.isNotEmpty()) out += listOf("") + on.map(::line)
        if (off.isNotEmpty()) out += listOf("", tr("Выключены:")) + off.map(::line)
        return out.joinToString("\n")
    }

    private fun line(file: ContentFile): String {
        val name = title(file).replace(SPACES, " ").trim()
        val version = file.version.trim()
        return if (version.isEmpty()) name else "$name — $version"
    }
}
