package net.millida.launcher.core.packs

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.loader.LoaderKind
import java.io.IOException
import java.net.URI

/**
 * A Feed The Beast modpack (desktop ftb.rs): its public API names the game,
 * the loader and every file with a checksum. Only client files from known
 * hosts, inside the build, are taken; the launcher's own records never come
 * from a pack.
 */
object FtbPacks {
    const val API = "https://api.feed-the-beast.com/v1/modpacks/public/modpack"

    /** Where FTB keeps pack files; nothing else is fetched for an FTB build. */
    val FILE_HOSTS = setOf("edge.forgecdn.net", "mediafilez.forgecdn.net", "files.feed-the-beast.com", "cdn.feed-the-beast.com", "cdn.modrinth.com")

    /** Files a pack can never write: the launcher keeps its own settings and launch records there. */
    private val SERVICE_FILES = setOf("millida-settings.json", "millida-pack.json", "millida-origin.json", "millida-bisect.json")

    private val SAFE_PART = Regex("^[A-Za-z0-9 ._+()\\[\\]'&,!~-]+$")

    fun packUrl(id: Long): String = "$API/$id"

    fun versionUrl(id: Long, versionId: Long): String = "$API/$id/$versionId"

    /** The newest public release, by time and not by name; any version when there is no release. */
    fun latestRelease(pack: JsonObject): JsonObject? {
        val list = (pack["versions"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        fun released(v: JsonObject) = (v["released"] as? JsonPrimitive)?.longOrNull ?: 0L
        return list.filter { text(it, "type") == "release" && (it["private"] as? JsonPrimitive)?.booleanOrNull != true }
            .maxByOrNull(::released)
            ?: list.maxByOrNull(::released)
    }

    /** `targets` entry of a kind ("game", "modloader"): its name and version. */
    fun target(version: JsonObject, kind: String): Pair<String, String>? =
        (version["targets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { text(it, "type") == kind }
            ?.let { text(it, "name") to text(it, "version") }

    fun loaderOf(manifest: JsonObject): Pair<LoaderKind, String> {
        val (name, version) = target(manifest, "modloader") ?: return LoaderKind.VANILLA to ""
        val kind = LoaderKind.entries.firstOrNull { it.id == name.lowercase() && it != LoaderKind.VANILLA }
            ?: throw IOException(tr("Загрузчик {name} лаунчер не ставит", name))
        return kind to version
    }

    /** One client file of the manifest, or null for a server-only or launcher file; a bad one stops the install. */
    @Throws(IOException::class)
    fun fileOf(entry: JsonObject): PackFileEntry? {
        if ((entry["serveronly"] as? JsonPrimitive)?.booleanOrNull == true) return null
        val dir = text(entry, "path").removePrefix("./").trim('/')
        val name = text(entry, "name")
        if (name.isEmpty() || name == "." || name == ".." || !SAFE_PART.matches(name)) {
            throw IOException(tr("Путь в сборке FTB выходит за её папку: {path}", "$dir/$name"))
        }
        val path = if (dir.isEmpty()) name else "$dir/$name"
        if (path.split('/').any { it.isEmpty() || it == "." || it == ".." || it.contains('\\') || it.contains(':') }) {
            throw IOException(tr("Путь в сборке FTB выходит за её папку: {path}", path))
        }
        if (path.split('/').any { it.lowercase() in SERVICE_FILES }) return null
        val sha1 = (text(entry, "sha1").ifEmpty { ((entry["hashes"] as? JsonObject)?.let { text(it, "sha1") }).orEmpty() }).lowercase()
        if (sha1.length != 40) throw IOException(tr("У файла {path} нет контрольной суммы", path))
        val urls = buildList {
            text(entry, "url").takeIf { it.isNotEmpty() }?.let(::add)
            (entry["mirrors"] as? JsonArray)?.forEach { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.let(::add) }
        }.filter(::hostOk)
        if (urls.isEmpty()) throw IOException(tr("Файл {path} лежит на чужом адресе", path))
        val size = (entry["size"] as? JsonPrimitive)?.longOrNull ?: 0L
        return PackFileEntry(path = path, urls = urls, sha1 = sha1, size = size)
    }

    /** What to install: the build's name, game, loader and files. */
    @Throws(IOException::class)
    fun plan(id: Long, pack: JsonObject, version: JsonObject, manifest: JsonObject): PackPlan {
        val game = target(manifest, "game")?.second?.takeIf { it.isNotBlank() } ?: throw IOException(tr("В сборке нет версии Minecraft"))
        val (loader, loaderVersion) = loaderOf(manifest)
        val files = (manifest["files"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::fileOf) }
        return PackPlan(
            name = text(pack, "name").ifBlank { "FTB" }.take(64),
            gameVersion = game,
            loader = loader,
            loaderVersion = loaderVersion,
            versionId = ((version["id"] as? JsonPrimitive)?.longOrNull ?: 0L).toString(),
            versionName = text(version, "name"),
            source = PackSource.FTB,
            sourceId = id.toString(),
            files = files,
        )
    }

    fun hostOk(url: String): Boolean {
        val parsed = runCatching { URI(url) }.getOrNull() ?: return false
        return parsed.scheme == "https" && parsed.port == -1 && parsed.userInfo == null && parsed.host?.lowercase() in FILE_HOSTS
    }

    private fun text(obj: JsonObject, key: String): String = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

    private fun JsonElement?.orEmpty(): JsonArray = this as? JsonArray ?: JsonArray(emptyList())
}
