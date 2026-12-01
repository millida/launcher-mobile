package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.rubies.GIFT_NOTE_MAX
import net.millida.launcher.core.rubies.GiftHistory
import net.millida.launcher.core.rubies.RubiesClient
import net.millida.launcher.core.rubies.ShopSource
import net.millida.launcher.core.rubies.giftKindOf
import net.millida.launcher.core.rubies.giftNote
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Desktop parity of gifts: what the phone reads from the service and what it sends.
 *
 * | вход                                              | вердикт                                             |
 * | ------------------------------------------------- | --------------------------------------------------- |
 * | история: подарок без вида                         | вещь (как на ПК)                                    |
 * | открыть подарок                                   | POST /rubies/gifts/{id}/open, id закодирован        |
 * | цена подарка                                      | GET /rubies/shop/gift/quote?code=                   |
 * | подарок вещи                                      | POST /rubies/shop/gift: code, to, source, requestId |
 * | записка: пробелы, пусто, длиннее 140              | обрезана и без пробелов по краям, пусто — нет поля   |
 * | PLUS / рубины другу                               | POST /gifts/friend с kind, product, requestId       |
 * | предложения друзьям                               | GET /gifts/friend/offers                            |
 */
class GiftsTest {

    private lateinit var server: MockWebServer

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun auth(): MillidaAuth {
        val vault = MemoryVault()
        vault.write(MillidaAuth.KEY_ACCESS, "token")
        return MillidaAuth(OkHttpClient(), vault, server.url("/v2").toString().trimEnd('/'))
    }

    private fun reply(body: String) {
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
    }

    private fun body(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `история читает получено и отправлено, старый подарок без вида — вещь`() {
        reply(
            """{"received":[
                {"id":"g1","from":{"userId":"u1","nickname":"Ник"},"item":{"code":"CAPE","name":"Плащ","rarity":"RARE"},
                 "message":"с днём","at":"2026-11-20T10:00:00Z","opened":false},
                {"id":"g2","kind":"PLUS","tier":"DIAMOND","from":null,"message":null,"at":"2026-11-21T10:00:00Z","opened":true},
                {"id":"g3","kind":"RUBIES","rubies":300,"from":{"userId":"u2","nickname":"Ан"},"at":"2026-11-22T10:00:00Z","opened":true}],
              "sent":[{"id":"s1","kind":"RUBIES","rubies":50,"to":{"userId":"u3","nickname":"Бо"},"price":60,
                 "money":{"currency":"RUB","minor":6000},"at":"2026-11-19T10:00:00Z","message":null}],
              "unopened":1}""",
        )
        val history: GiftHistory = runBlocking { RubiesClient(auth()).giftHistory() }
        assertEquals("request path", "/v2/rubies/gifts", server.takeRequest().path)
        assertEquals(1, history.unopened)
        assertEquals("Плащ", history.received[0].item?.name)
        assertFalse(history.received[0].opened)
        assertEquals("с днём", history.received[0].message)
        assertEquals("DIAMOND", history.received[1].tier)
        assertNull(history.received[1].from)
        assertEquals(300L, history.received[2].rubies)
        assertEquals(60L, history.sent[0].price)
        assertEquals("Бо", history.sent[0].to?.nickname)
        assertEquals("ITEM", giftKindOf(null))
        assertEquals("ITEM", giftKindOf(""))
        assertEquals("PLUS", giftKindOf("PLUS"))
    }

    @Test
    fun `открытие шлёт POST с закодированным id и возвращает открытый подарок`() {
        reply("""{"id":"g 1","kind":"RUBIES","rubies":300,"opened":true,"from":{"userId":"u2","nickname":"Ан"}}""")
        val opened = runBlocking { RubiesClient(auth()).openGift("g 1") }
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v2/rubies/gifts/g%201/open", request.path)
        assertEquals("{}", request.body.readUtf8())
        assertTrue(opened.opened)
        assertEquals(300L, opened.rubies)
    }

    @Test
    fun `цена подарка идёт GET с кодом вещи`() {
        reply("""{"price":420,"basePrice":600,"discountPct":30}""")
        val quote = runBlocking { RubiesClient(auth()).giftQuote("CAPE") }
        assertEquals("/v2/rubies/shop/gift/quote?code=CAPE", server.takeRequest().path)
        assertEquals(420L, quote.price)
        assertEquals(600L, quote.basePrice)
    }

    @Test
    fun `подарок вещи несёт код, друга, витрину, ключ попытки и записку`() {
        reply("""{"balance":80,"price":420,"to":{"userId":"u9","nickname":"Ник"},"granted":[{"code":"CAPE","name":"Плащ"}]}""")
        val sent = runBlocking {
            RubiesClient(auth()).giftItem("CAPE", "u9", ShopSource.DAY, "k1", "  с Новым годом  ", expect = 420)
        }
        val request = server.takeRequest()
        assertEquals("/v2/rubies/shop/gift", request.path)
        val sentBody = body(request.body.readUtf8())
        assertEquals("CAPE", sentBody["code"]?.jsonPrimitive?.content)
        assertEquals("u9", sentBody["to"]?.jsonPrimitive?.content)
        assertEquals("day", sentBody["source"]?.jsonPrimitive?.content)
        assertEquals("k1", sentBody["requestId"]?.jsonPrimitive?.content)
        assertEquals("с Новым годом", sentBody["message"]?.jsonPrimitive?.content)
        assertEquals("цена, которую видел игрок", "420", sentBody["expect"]?.jsonPrimitive?.content)
        assertEquals(80L, sent.balance)
        assertEquals("Ник", sent.to?.nickname)
        assertEquals("CAPE", sent.granted.single().code)
    }

    @Test
    fun `пустая записка не уходит в запросе`() {
        reply("""{"balance":80,"price":420}""")
        runBlocking { RubiesClient(auth()).giftItem("CAPE", "u9", ShopSource.WARDROBE, "k2", "   ") }
        val sentBody = body(server.takeRequest().body.readUtf8())
        assertFalse("message" in sentBody)
        assertFalse("цены не было — expect не уходит", "expect" in sentBody)
        assertEquals("wardrobe", sentBody["source"]?.jsonPrimitive?.content)
    }

    @Test
    fun `нулевая цена на плитке тоже уходит как expect`() {
        reply("""{"balance":80,"price":0}""")
        runBlocking { RubiesClient(auth()).giftItem("CAPE", "u9", ShopSource.DAY, "k3", null, expect = 0) }
        assertEquals("0", body(server.takeRequest().body.readUtf8())["expect"]?.jsonPrimitive?.content)
        reply("""{"balance":80,"granted":[]}""")
        runBlocking { RubiesClient(auth()).buy("CAPE", ShopSource.DAY, expect = 0) }
        assertEquals("покупка за ◆0 не списывает другую сумму молча", "0", body(server.takeRequest().body.readUtf8())["expect"]?.jsonPrimitive?.content)
    }

    @Test
    fun `предложения друзьям разбираются и подарок PLUS шлёт kind и product`() {
        reply(
            """{"items":[
                {"kind":"PLUS","product":"PLUS","title":"PLUS на месяц","rubies":0,"currency":"RUB","priceMinor":29900},
                {"kind":"RUBIES","product":"P500","title":"500","rubies":500,"currency":"USD","priceMinor":995}]}""",
        )
        val offers = runBlocking { RubiesClient(auth()).giftOffers() }
        assertEquals("/v2/gifts/friend/offers", server.takeRequest().path)
        assertEquals(2, offers.size)
        assertEquals("USD", offers[1].currency)

        reply("""{"id":"gf1","to":{"userId":"u9","nickname":"Ник"}}""")
        val sent = runBlocking { RubiesClient(auth()).giftOffer(offers[0], "u9", "k3", null) }
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v2/gifts/friend", request.path)
        val sentBody = body(request.body.readUtf8())
        assertEquals("PLUS", sentBody["kind"]?.jsonPrimitive?.content)
        assertEquals("PLUS", sentBody["product"]?.jsonPrimitive?.content)
        assertEquals("u9", sentBody["to"]?.jsonPrimitive?.content)
        assertEquals("k3", sentBody["requestId"]?.jsonPrimitive?.content)
        assertFalse("message" in sentBody)
        assertEquals("gf1", sent.id)
    }

    @Test
    fun `записка режется по кодовым точкам и не длиннее лимита`() {
        assertNull(giftNote(null))
        assertNull(giftNote("  \n "))
        assertEquals("привет", giftNote("  привет  "))
        val emoji = "😀".repeat(GIFT_NOTE_MAX + 10)
        val clipped = giftNote(emoji)!!
        assertEquals(GIFT_NOTE_MAX, clipped.codePointCount(0, clipped.length))
    }
}
