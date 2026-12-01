package net.millida.launcher.core.media

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.i18n.tr
import net.millida.launcher.core.mojang.MojangJson
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder

@Serializable
data class WallpaperCard(
    val id: String = "",
    val name: String = "",
    val author: String = "",
    val thumbUrl: String = "",
    val imageUrl: String = "",
    val downloads: Long = 0,
    val likes: Long = 0,
    val liked: Boolean = false,
    val mine: Boolean = false,
)

@Serializable
data class WallpaperPage(val items: List<WallpaperCard> = emptyList(), val total: Int = 0)

/** One of the player's own published wallpapers (desktop OwnWallpaper): moderated before it shows in the library. */
@Serializable
data class OwnWallpaper(
    val id: String = "",
    val name: String = "",
    val thumbUrl: String = "",
    /** PENDING | ACTIVE | REJECTED */
    val status: String = "PENDING",
    val moderationNote: String? = null,
)

@Serializable
data class WallpaperLike(val liked: Boolean = false, val likes: Long = 0)

/**
 * The shared wallpaper library (desktop wallpaper.rs, wallpaperLib.ts): pages
 * by popular, new or liked, a search, likes. The file is fetched from an
 * address the launcher builds itself, never from one the answer names.
 */
class WallpaperLibrary(private val auth: MillidaAuth, private val http: OkHttpClient, private val apiBase: String) {

    suspend fun page(sort: String, query: String, offset: Int): WallpaperPage {
        val q = query.trim().takeIf { it.isNotEmpty() }?.let { "&q=" + URLEncoder.encode(it, "UTF-8") }.orEmpty()
        val path = "$BASE?sort=${sort.takeIf { it in SORTS } ?: "popular"}&limit=$PAGE&offset=${offset.coerceAtLeast(0)}$q"
        return MojangJson.decodeFromJsonElement(WallpaperPage.serializer(), auth.publicCall(path, "GET", null))
    }

    suspend fun like(id: String): WallpaperLike =
        MojangJson.decodeFromJsonElement(WallpaperLike.serializer(), auth.authorizedElement(item(id) + "/like", "POST", buildJsonObject { }))

    /** The download counter; a lost bump is not worth bothering the player. */
    suspend fun installed(id: String) {
        runCatching { auth.publicCall(item(id) + "/installed", "POST", buildJsonObject { }) }
    }

    suspend fun mine(): List<OwnWallpaper> =
        MojangJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(OwnWallpaper.serializer()), auth.authorizedElement("$BASE/mine", "GET", null))

    /** Sends a picture for moderation (desktop publish_wallpaper): the file as multipart with its name. */
    suspend fun publish(bytes: ByteArray, name: String) {
        val title = publishName(name) ?: throw IOException(tr("Дай фону название до 64 знаков"))
        if (bytes.size > PUBLISH_MAX_BYTES) throw IOException(tr("Картинка больше {0} МБ", PUBLISH_MAX_BYTES / 1024 / 1024))
        val (mime, ext) = imageType(bytes) ?: throw IOException(tr("Файл не похож на изображение"))
        auth.authorizedUpload(BASE, "wallpaper.$ext", mime, bytes, mapOf("name" to title))
    }

    suspend fun remove(id: String) {
        auth.authorizedElement(item(id), "DELETE", null)
    }

    /** The picture's bytes, at most [MAX_BYTES]. */
    fun file(id: String): ByteArray {
        val request = Request.Builder().url(apiBase + item(id) + "/file").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException(tr("Фон не скачался — повтори через минуту"))
            val body = response.body ?: throw IOException(tr("Фон не скачался — повтори через минуту"))
            val out = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > MAX_BYTES) throw IOException(tr("Картинка больше {0} МБ", MAX_BYTES / 1024 / 1024))
                }
            }
            return out.toByteArray()
        }
    }

    companion object {
        const val BASE = "/launcher/wallpapers"
        const val PAGE = 24
        const val MAX_BYTES = 12 * 1024 * 1024
        val SORTS = listOf("popular", "new", "liked")

        const val PUBLISH_MAX_BYTES = 15 * 1024 * 1024
        const val NAME_MAX = 64

        /** A name for the library: trimmed, 1–64 characters, no control characters. */
        fun publishName(raw: String): String? {
            val name = raw.trim()
            val length = name.codePointCount(0, name.length)
            if (length == 0 || length > NAME_MAX || name.any { it.isISOControl() }) return null
            return name
        }

        /** PNG, JPEG or WebP by their first bytes, as the service accepts them. */
        fun imageType(bytes: ByteArray): Pair<String, String>? {
            fun at(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
            return when {
                at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47 -> "image/png" to "png"
                at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF -> "image/jpeg" to "jpg"
                at(0) == 'R'.code && at(1) == 'I'.code && at(2) == 'F'.code && at(3) == 'F'.code &&
                    at(8) == 'W'.code && at(9) == 'E'.code && at(10) == 'B'.code && at(11) == 'P'.code -> "image/webp" to "webp"
                else -> null
            }
        }

        /** What the player sees about their own wallpaper's review (desktop statusText). */
        fun statusText(wallpaper: OwnWallpaper): String = when (wallpaper.status) {
            "ACTIVE" -> tr("Опубликован")
            "REJECTED" -> wallpaper.moderationNote?.trim()?.takeIf { it.isNotEmpty() }?.let { tr("Отклонён: {reason}", it) } ?: tr("Отклонён")
            else -> tr("На проверке")
        }

        /** Library ids are cuids: anything else never becomes a path. */
        fun idValid(id: String): Boolean = id.length in 20..32 && id.all { it in 'a'..'z' || it in '0'..'9' }

        private fun item(id: String): String {
            if (!idValid(id)) throw IOException(tr("Такого фона нет в библиотеке"))
            return "$BASE/$id"
        }
    }
}
