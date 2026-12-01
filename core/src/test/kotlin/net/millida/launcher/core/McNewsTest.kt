package net.millida.launcher.core

import kotlinx.serialization.json.Json
import net.millida.launcher.core.news.McNews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Mojang's news feed (desktop mcnews.rs). */
class McNewsTest {

    @Test
    fun `новости Java с безопасными ссылками, свежие первыми`() {
        val news = McNews.parse(
            Json.parseToJsonElement(
                """{"entries":[
                  {"id":"a","title":"Old Java","date":"2026-01-01","newsType":["Java"],"readMoreLink":"https://www.minecraft.net/a","newsPageImage":{"url":"/images/a.png"}},
                  {"id":"b","title":"Bedrock only","date":"2026-05-01","newsType":["Bedrock"]},
                  {"id":"c","title":"New Java","date":"2026-06-01","newsType":["Java","Bedrock"],"readMoreLink":"javascript:alert(1)"},
                  {"id":"d","title":"","date":"2026-07-01","newsType":["Java"]}]}""",
            ),
        )
        assertEquals(listOf("New Java", "Old Java"), news.map { it.title })
        assertEquals("https://launchercontent.mojang.com/images/a.png", news[1].image)
        assertNull(news[0].link)
    }
}
