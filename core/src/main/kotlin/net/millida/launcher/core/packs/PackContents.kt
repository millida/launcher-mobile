package net.millida.launcher.core.packs

/**
 * «Состав» of a catalogue pack before it is downloaded (desktop pack_contents.rs):
 * the archive is the game folder itself, so only a plain name right inside
 * mods/, resourcepacks/ or shaderpacks/ is listed and the rest (configs,
 * worlds, scripts) is counted as bundled files.
 */
data class PackContents(
    val mods: List<String>,
    val resourcepacks: List<String>,
    val shaderpacks: List<String>,
    val bundled: Int,
) {
    val empty: Boolean get() = mods.isEmpty() && resourcepacks.isEmpty() && shaderpacks.isEmpty() && bundled == 0

    companion object {
        fun of(entries: List<String>): PackContents {
            val mods = ArrayList<String>()
            val packs = ArrayList<String>()
            val shaders = ArrayList<String>()
            var bundled = 0
            for (raw in entries) {
                val path = raw.replace('\\', '/').trimStart('/')
                if (path.isEmpty() || path.endsWith('/')) continue
                val dir = path.substringBefore('/', "")
                val name = path.substringAfter('/', "")
                val list = when {
                    name.isEmpty() || '/' in name -> null
                    dir == "mods" -> mods
                    dir == "resourcepacks" -> packs
                    dir == "shaderpacks" -> shaders
                    else -> null
                }
                if (list != null) list += name else bundled++
            }
            val sorted = { list: List<String> -> list.sortedBy { it.lowercase() } }
            return PackContents(sorted(mods), sorted(packs), sorted(shaders), bundled)
        }
    }
}
