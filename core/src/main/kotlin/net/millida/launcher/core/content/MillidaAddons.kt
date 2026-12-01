package net.millida.launcher.core.content

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.millida.launcher.core.i18n.tr
import java.io.File
import java.util.zip.ZipFile

/**
 * An add-on to the Millida mod: a jar that declares the mod as a dependency and
 * ships none of its classes. The only such jars seen so far rewrite what the
 * player owns, and the mod refuses foreign patches, so they are turned off before
 * a launch with the mod. Desktop 28fa80cc (engine/content/safety.rs).
 */
object MillidaAddons {
    const val MOD_ID = "millida"

    private const val OWN_PACKAGE = "net/millida/"
    private const val MAX_METADATA_BYTES = 256 * 1024

    private val LOADER_METADATA = listOf("fabric.mod.json", "quilt.mod.json", "META-INF/mods.toml", "META-INF/neoforge.mods.toml")

    fun reason(): String = tr("Подменяет проверки мода Millida, чтобы открыть косметику без покупки. С ним косметика Millida не работает")

    /** [names] are the entries of the jar, [read] gives the text of a metadata entry or null when it is absent. */
    fun patches(names: Collection<String>, read: (String) -> String?): Boolean {
        if (names.any { it.startsWith(OWN_PACKAGE) }) return false
        return LOADER_METADATA.any { meta ->
            if (meta !in names) return@any false
            val text = read(meta) ?: return@any false
            declaresMillida(meta, text)
        }
    }

    /** Whether the jar at [file] is an add-on of the Millida mod. A jar that does not open is not one. */
    fun patchesJar(file: File): Boolean = runCatching {
        ZipFile(file).use { zip ->
            val names = zip.entries().toList().filterNot { it.isDirectory }.map { it.name }
            patches(names) { name ->
                zip.getEntry(name)?.let { entry ->
                    zip.getInputStream(entry).use { stream -> readText(stream) }
                }
            }
        }
    }.getOrDefault(false)

    internal fun declaresMillida(meta: String, text: String): Boolean {
        if (meta.endsWith(".toml")) {
            return text.lineSequence().any { line ->
                val compact = line.filterNot { it.isWhitespace() }
                compact.startsWith("modId=\"$MOD_ID\"") || compact.startsWith("modId='$MOD_ID'")
            }
        }
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return false
        val fabric = listOf("depends", "recommends", "suggests").any { key ->
            (root[key] as? JsonObject)?.containsKey(MOD_ID) == true
        }
        val quilt = ((root["quilt_loader"] as? JsonObject)?.get("depends") as? JsonArray)?.any { dep ->
            (dep as? JsonPrimitive)?.content == MOD_ID || ((dep as? JsonObject)?.get("id") as? JsonPrimitive)?.content == MOD_ID
        } == true
        return fabric || quilt
    }

    private fun readText(stream: java.io.InputStream): String {
        val buffer = ByteArray(MAX_METADATA_BYTES)
        var read = 0
        while (read < buffer.size) {
            val step = stream.read(buffer, read, buffer.size - read)
            if (step <= 0) break
            read += step
        }
        return String(buffer, 0, read, Charsets.UTF_8)
    }
}
