package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.media.WallpaperLibrary
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared wallpaper library (desktop wallpaper.rs tests). */
class WallpaperLibraryTest {

    @Test
    fun `страница, поиск и файл только по своему адресу`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"items":[{"id":"ckabcdefghijklmnopqrst","name":"Лес","likes":3}],"total":1}"""))
        server.enqueue(MockResponse().setBody("PNGDATA"))
        server.start()
        val base = server.url("/v2").toString().trimEnd('/')
        val library = WallpaperLibrary(MillidaAuth(OkHttpClient(), MemoryVault(), base), OkHttpClient(), base)

        val page = library.page("weird", " лес ", -5)
        assertEquals("Лес", page.items.single().name)
        assertEquals("/v2/launcher/wallpapers?sort=popular&limit=24&offset=0&q=%D0%BB%D0%B5%D1%81", server.takeRequest().path)
        assertEquals("PNGDATA", String(library.file("ckabcdefghijklmnopqrst")))
        assertEquals("/v2/launcher/wallpapers/ckabcdefghijklmnopqrst/file", server.takeRequest().path)
        assertFalse(WallpaperLibrary.idValid("../../etc/passwd"))
        assertTrue(runCatching { library.file("../x") }.isFailure)
        server.shutdown()
    }

    @Test
    fun `свой фон уходит на проверку файлом с названием`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"id":"ckabcdefghijklmnopqrst","status":"PENDING"}"""))
        server.start()
        val base = server.url("/v2").toString().trimEnd('/')
        val vault = MemoryVault().apply { write(MillidaAuth.KEY_ACCESS, "token") }
        val library = WallpaperLibrary(MillidaAuth(OkHttpClient(), vault, base), OkHttpClient(), base)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        library.publish(png, "  Мой лес  ")
        val sent = server.takeRequest()
        assertEquals("/v2/launcher/wallpapers", sent.path)
        assertEquals("Bearer token", sent.getHeader("Authorization"))
        val body = sent.body.readUtf8()
        assertTrue(body.contains("name=\"name\"") && body.contains("Мой лес") && body.contains("filename=\"wallpaper.png\""))
        assertTrue("не картинка не отправляется", runCatching { library.publish("hello".toByteArray(), "x") }.isFailure)
        assertEquals(null, WallpaperLibrary.publishName("   "))
        assertEquals(null, WallpaperLibrary.publishName("a".repeat(65)))
        server.shutdown()
    }
}
