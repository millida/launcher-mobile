package net.millida.launcher.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.millida.launcher.core.account.MemoryVault
import net.millida.launcher.core.account.MillidaAuth
import net.millida.launcher.core.rubies.CreatorClient
import net.millida.launcher.core.rubies.PackQuest
import net.millida.launcher.core.rubies.PlusStatus
import net.millida.launcher.core.rubies.PlusTerm
import net.millida.launcher.core.rubies.QuestState
import net.millida.launcher.core.rubies.RubiesClient
import net.millida.launcher.core.rubies.WeeklyAny
import net.millida.launcher.core.rubies.WelcomeGift
import net.millida.launcher.core.rubies.RubyItem
import net.millida.launcher.core.rubies.ShopSource
import net.millida.launcher.core.rubies.creatorErrorText
import net.millida.launcher.core.rubies.isMissingRoute
import net.millida.launcher.core.rubies.normalizeCreatorCode
import net.millida.launcher.core.rubies.questProgress
import net.millida.launcher.core.rubies.questState
import net.millida.launcher.core.rubies.questsOf
import net.millida.launcher.core.rubies.chestItemCode
import net.millida.launcher.core.rubies.weeklyOf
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
 * Desktop parity of the shop economy: what the phone reads from the service and
 * what leaves it when rubies are spent.
 *
 * | вход                                                  | вердикт                                                     |
 * | ----------------------------------------------------- | ----------------------------------------------------------- |
 * | /rubies/weekly со ступенями                           | путь недели (звёзды, докупка)                               |
 * | /rubies/weekly с часами и выбором                     | посылка недели                                              |
 * | /rubies/weekly чужой формы                            | ничего не рисуем — блок не падает                           |
 * | задание сборки без вещи                               | строка выброшена                                            |
 * | задание: забрано / есть / готово / играть             | состояние кнопки как на ПК                                  |
 * | подарок новичку: выдан / повтор / без вещи            | праздник только на свежую выдачу                            |
 * | 404 без текста / «Cannot POST» / «Код не найден»      | нет адреса → «скоро», есть служба → «Код не найден»/текст   |
 * | покупка рентгена, докупка фрагментов, звёзд, задание  | ровно один POST с телом ПК, путь закодирован                |
 * | покупка и докупка с ценой, что видел игрок            | `expect` в теле; цена 0 или нет — поля нет                  |
 * | цены гардероба пачками по 40                          | null/0/строка — не продаётся                                |
 * | промокод: « sale10 » / пустой / цена 0 / покупка с ним | SALE10 в теле / без запроса / отказ / promo в теле пакета |
 * | PLUS: срок 3 мес / зарубежная карта / месяц            | months / gateway=stripe без months / только tier |
 * | сроки: нет 1 мес / нет длинных / кошелёк / мусор        | пусто — платится помесячно                       |
 * | код расцветки: голый + имя / уже с ~ / без имени      | CODE~имя / как есть / как есть                              |
 */
class RubiesEconomyTest {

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

    private fun reply(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test
    fun `форма недельного ответа выбирает блок`() {
        val cases = listOf(
            Triple(
                """{"weekKey":40,"resetsAt":"2026-10-05T21:00:00Z","stars":8,"need":10,"prize":{"code":"CAPE","name":"Плащ"},
                   "prizePrice":900,"steps":[{"at":3,"reward":{"kind":"SHARDS","amount":20},"claimed":true},
                   {"at":10,"reward":{"kind":"ITEM","item":{"code":"CAPE","name":"Плащ"}},"claimed":false}],
                   "tasks":[{"code":"hours","title":"Играй","stars":5,"earned":3,"progress":3.5,"target":5,"unit":"ч"}],
                   "plus":false,"plusHoursBoost":2,"boost":{"available":true,"missing":2,"pricePerStar":60,"price":120}}""",
                "path",
                "путь со ступенями — новый блок с докупкой звёзд",
            ),
            Triple(
                """{"hours":1.5,"need":3,"ready":false,"choices":null,"claimedAt":null,"resetsAt":"2026-10-05T21:00:00Z"}""",
                "parcel",
                "служба сейчас отдаёт посылку — старый блок не должен пропасть",
            ),
            Triple("""{"hours":"1","need":3,"resetsAt":"x"}""", "unknown", "часы строкой — чужая форма, а не посылка"),
            Triple("""{"hours":1,"need":0,"resetsAt":"x"}""", "unknown", "порог ноль — делить не на что"),
            Triple("""[]""", "unknown", "список вместо объекта не роняет магазин"),
        )
        for ((body, expected, why) in cases) {
            val kind = when (weeklyOf(json(body))) {
                is WeeklyAny.Path -> "path"
                is WeeklyAny.Parcel -> "parcel"
                WeeklyAny.Unknown -> "unknown"
            }
            assertEquals(why, expected, kind)
        }
        val path = (weeklyOf(json(cases[0].first)) as WeeklyAny.Path).path
        assertEquals("вещь недели — ступень ITEM", 10, path.prizeStep?.at)
        assertFalse("8 из 10 — путь не пройден", path.done)
        assertEquals("докупка — ровно недостающие звёзды", 2, path.boost?.missing)
    }

    @Test
    fun `задания сборок без вещи выбрасываются`() {
        val quests = questsOf(
            json(
                """{"quests":[{"code":"a","title":"A","item":{"code":"HALO","name":"Нимб"},"minutes":10,"needMinutes":60},
                   {"code":"b","title":"B","item":null},{"code":"c","title":"C"},"мусор"]}""",
            ),
        )
        assertEquals("остаётся только задание с вещью — ПК делает так же", listOf("a"), quests.map { it.code })
        assertTrue("ответ без quests — пусто, а не ошибка", questsOf(json("""{"x":1}""")).isEmpty())
    }

    @Test
    fun `состояние задания как на ПК`() {
        val base = PackQuest(code = "q", minutes = 20, needMinutes = 60, item = RubyItem(code = "HALO"))
        val cases = listOf(
            Triple(base.copy(claimed = true, owned = true, done = true), QuestState.Claimed, "забранное важнее «есть»"),
            Triple(base.copy(owned = true, done = true), QuestState.Owned, "вещь уже есть — забирать нечего"),
            Triple(base.copy(done = true), QuestState.Claim, "выполнено — кнопка «Забрать»"),
            Triple(base, QuestState.Play(40), "осталось 40 минут"),
            Triple(base.copy(minutes = 60), QuestState.Play(1), "не done, но минуты вышли — минимум одна, не ноль"),
            Triple(base.copy(minutes = -5), QuestState.Play(60), "отрицательные минуты службы не уменьшают остаток"),
        )
        for ((quest, expected, why) in cases) assertEquals(why, expected, questState(quest))
        assertEquals("без порога полоса полная", 1f, questProgress(base.copy(needMinutes = 0)))
        assertEquals("полоса не вылезает за край", 1f, questProgress(base.copy(minutes = 90)))
    }

    @Test
    fun `подарок новичку празднуется только при свежей выдаче`() {
        val halo = RubyItem(code = "HALO", name = "Нимб")
        val cases = listOf(
            Triple(WelcomeGift(item = halo, claimed = true, granted = true), true, "выдан сейчас"),
            Triple(WelcomeGift(item = halo, claimed = true, granted = null), true, "старая служба без granted — как ПК, показываем"),
            Triple(WelcomeGift(item = halo, claimed = true, granted = false), false, "повтор ничего не выдал — праздник был бы враньём"),
            Triple(WelcomeGift(item = null, claimed = true, granted = true), false, "без вещи показать нечего"),
        )
        for ((gift, expected, why) in cases) assertEquals(why, expected, gift.fresh)
    }

    @Test
    fun `тексты кода автора различают нет адреса и нет кода`() {
        val cases = listOf(
            Triple("сервер ответил 404", false, CreatorClient.SOON),
            Triple("Cannot POST /v2/launcher/creator-code", false, CreatorClient.SOON),
            Triple("сервер ответил 404", true, "Код не найден"),
            Triple("Код не найден", true, "Код не найден"),
            Triple("Код не найден", false, "Код не найден"),
            Triple("Свой код вводить нельзя", true, "Свой код вводить нельзя"),
        )
        for ((raw, live, expected) in cases) {
            assertEquals("«$raw», служба жива: $live", expected, creatorErrorText(raw, live))
        }
        assertTrue("голый Not Found — нет адреса", isMissingRoute("Not Found"))
        assertFalse("текст службы — не отсутствие адреса", isMissingRoute("Код не найден"))
        assertEquals("код приводится к верхнему регистру", "MILLI", normalizeCreatorCode("  milli "))
        assertNull("пустой код не уходит", normalizeCreatorCode("   "))
        assertNull("длиннее 32 — не уходит", normalizeCreatorCode("A".repeat(33)))
    }

    @Test
    fun `рентген-кейс покупается одним POST с id`() = runBlocking {
        reply("""{"balance":40,"item":{"code":"WINGS~gold","name":"Крылья","rarity":"EPIC"},"chestId":"x1"}""")

        val bought = RubiesClient(auth()).buyXray("offer 1")

        val request = server.takeRequest()
        assertEquals("/v2/rubies/xray/buy", request.path)
        assertEquals("POST", request.method)
        assertEquals("кейс называется своим id", "offer 1", Json.parseToJsonElement(request.body.readUtf8()).jsonObject["id"]?.jsonPrimitive?.content)
        assertEquals("баланс после покупки", 40L, bought.balance)
        assertEquals("вещь из ответа, а не из витрины", "WINGS~gold", bought.item.code)
        assertEquals("ровно один запрос — повтора покупки нет", 1, server.requestCount)
    }

    @Test
    fun `докупка фрагментов и звёзд уходят с телом ПК`() = runBlocking {
        reply("""{"balance":10,"price":90,"granted":[{"code":"HALO~gold","name":"Нимб"}]}""")
        reply("""{"path":{"stars":10,"need":10,"steps":[],"tasks":[]},"balance":5}""")
        val client = RubiesClient(auth())

        val done = client.completeFragments("HALO~gold")
        val boosted = client.boostWeekly(2)

        val fragments = server.takeRequest()
        assertEquals("/v2/rubies/fragments/complete", fragments.path)
        assertTrue("вещь-расцветка кодом", fragments.body.readUtf8().contains("\"code\":\"HALO~gold\""))
        assertEquals("HALO~gold", done.granted.single().code)
        val boost = server.takeRequest()
        assertEquals("/v2/rubies/weekly/boost", boost.path)
        assertEquals("звёзды числом", "2", Json.parseToJsonElement(boost.body.readUtf8()).jsonObject["stars"]?.jsonPrimitive?.content)
        assertTrue("путь после докупки пройден", boosted.path.done)
    }

    @Test
    fun `задание сборки забирается по закодированному коду`() = runBlocking {
        reply("""{"quest":{"code":"pack a","claimed":true,"item":{"code":"HALO"}},"item":{"code":"HALO","name":"Нимб"}}""")

        val claim = RubiesClient(auth()).claimQuest("pack a")

        assertEquals("/v2/rubies/quests/pack%20a/claim", server.takeRequest().path)
        assertTrue(claim.quest.claimed)
        assertEquals("задание выдаёт вещь целиком, а не фрагменты", "HALO", claim.item?.code)
    }

    @Test
    fun `код автора без адреса на службе — баннер в режиме скоро`() = runBlocking {
        reply("""{"statusCode":404,"message":"Cannot GET /v2/launcher/creator-code","error":"Not Found"}""", 404)
        reply("""{"code":null}""")
        reply("""{"code":"MILLI","name":"Милли","since":"2026-09-24T10:00:00Z","bonus":{"chestId":"c1","tier":"RARE"}}""")
        val creators = CreatorClient(auth())

        val missing = creators.load()
        val empty = creators.load()
        val answer = creators.set(" milli ", live = true)

        assertFalse("нет адреса — служба не жива, ввод ответит «скоро»", missing.live)
        assertTrue("служба ответила — жива", empty.live)
        assertNull("code:null — никого не поддерживает", empty.current)
        server.takeRequest()
        server.takeRequest()
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertTrue("код уходит обрезанным и заглавным", post.body.readUtf8().contains("\"code\":\"MILLI\""))
        assertEquals("сундук за первый код", "RARE", answer.bonus?.tier)
    }

    @Test
    fun `покупка и докупка несут цену, что видел игрок`() = runBlocking {
        reply("""{"balance":10,"granted":[]}""")
        reply("""{"balance":10,"granted":[]}""")
        reply("""{"balance":10,"price":90,"granted":[]}""")
        val client = RubiesClient(auth())

        client.buy("CAP", ShopSource.WARDROBE, 300)
        client.buy("CAP", ShopSource.WARDROBE, 0)
        client.completeFragments("HALO~gold", 90)

        val priced = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("цена с плитки уходит в expect", "300", priced["expect"]?.jsonPrimitive?.content)
        val zero = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("ноль, проскочивший до покупки, тоже уходит: служба откажет, а не спишет другую сумму", "0", zero["expect"]?.jsonPrimitive?.content)
        val top = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("докупка — цена из окна подтверждения", "90", top["expect"]?.jsonPrimitive?.content)
    }

    @Test
    fun `цены гардероба спрашиваются у службы пачками`() = runBlocking {
        val codes = (1..41).map { "C$it" } + "CAPE~red"
        reply("""{"prices":{"C1":120,"C2":null,"C3":0,"C4":"50","C5":99.0}}""")
        reply("""{"prices":{"C41":70,"CAPE~red":300}}""")

        val prices = RubiesClient(auth()).quoteWardrobe(codes + "C1" + "")

        val first = server.takeRequest().path.orEmpty()
        assertTrue(first, first.startsWith("/v2/rubies/shop/quote?source=wardrobe&codes=C1,C2,"))
        assertEquals("в одной пачке не больше 40 кодов", 40, first.substringAfter("codes=").split(',').size)
        val second = server.takeRequest().path.orEmpty()
        assertTrue("расцветка закодирована: $second", second.endsWith("codes=C41,CAPE%7Ered"))
        assertEquals("повтор и пустой код не спрашиваем", 2, server.requestCount)
        assertEquals(120L, prices["C1"])
        assertNull("снята с продажи", prices["C2"])
        assertNull("цена 0 — сбой, не продаём", prices["C3"])
        assertNull("строка вместо числа — не цена", prices["C4"])
        assertEquals(99L, prices["C5"])
        assertNull("служба промолчала", prices["C6"])
        assertEquals(300L, prices["CAPE~red"])
    }

    @Test
    fun `код расцветки без двойного суффикса`() {
        assertEquals("CAPE~red", chestItemCode("CAPE", "red"))
        assertEquals("служба уже прислала расцветку", "CAPE~red", chestItemCode("CAPE~red", "red"))
        assertEquals("CAPE", chestItemCode("CAPE", null))
        assertEquals("CAPE", chestItemCode("CAPE", " "))
    }

    @Test
    fun `промокод пакета считает служба, покупка несёт код`() = runBlocking {
        reply("""{"code":"SALE10","percent":10,"pack":"P500","kopecks":44900,"quote":{}}""")
        reply("""{"code":"SALE10","percent":10,"pack":"P500","kopecks":0}""")
        reply("""{"pack":"P500","rubies":500,"kopecks":449.0,"balance":500}""")
        reply("""{"pack":"P500","rubies":500,"kopecks":499.0,"balance":1000}""")
        val client = RubiesClient(auth())

        val promo = client.previewPackPromo("P500", "  sale10 ")
        val ask = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("SALE10", ask["code"]?.jsonPrimitive?.content)
        assertEquals("P500", ask["pack"]?.jsonPrimitive?.content)
        assertEquals(44900L, promo.kopecks)
        assertEquals(10, promo.percent)

        val empty = runCatching { client.previewPackPromo("P500", "   ") }
        assertTrue("пустой код — отказ без запроса", empty.isFailure)
        val free = runCatching { client.previewPackPromo("P500", "SALE10") }
        assertTrue("цена 0 — не скидка, а сбой", free.isFailure)
        server.takeRequest()

        client.buyPack("P500", "SALE10")
        assertEquals("SALE10", Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["promo"]?.jsonPrimitive?.content)
        client.buyPack("P500")
        assertNull("без кода поля нет", Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["promo"])
    }

    @Test
    fun `подписка PLUS несёт срок или зарубежную карту`() = runBlocking {
        repeat(3) { reply("""{"subscriptionId":"s","paymentUrl":"https://pay.antilopay.com/x"}""") }
        val client = RubiesClient(auth())

        client.subscribePlus("PLUS", months = 3)
        client.subscribePlus("DIAMOND", stripe = true, months = 12)
        client.subscribePlus("PLUS")

        val term = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("3", term["months"]?.jsonPrimitive?.content)
        val stripe = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("stripe", stripe["gateway"]?.jsonPrimitive?.content)
        assertNull("зарубежная карта платит помесячно", stripe["months"])
        val plain = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals(setOf("tier"), plain.keys)
    }

    @Test
    fun `сроки PLUS показываются только когда есть выбор`() {
        fun term(months: Int, tier: String = "PLUS", available: Boolean = true) = PlusTerm(tier, months, 29900L * months, if (months > 1) 10 else 0, available)
        val full = PlusStatus(terms = listOf(term(12), term(1), term(3, available = false), term(1, "DIAMOND"), term(6)))
        assertEquals("по возрастанию, без чужого тарифа и без 6 мес", listOf(1, 3, 12), full.termsOf("PLUS").map { it.months })
        assertEquals("у Diamond нет длинных — выбора нет", emptyList<PlusTerm>(), full.termsOf("DIAMOND"))
        assertEquals(emptyList<PlusTerm>(), PlusStatus(terms = listOf(term(3), term(12))).termsOf("PLUS"))
        assertEquals("кошелёк в долларах — только месяц", emptyList<PlusTerm>(), full.copy(checkout = "dollar-wallet").termsOf("PLUS"))
        assertEquals(12, full.chosenTerm("PLUS", 12)?.months)
        assertNull("закрытый срок не купить", full.chosenTerm("PLUS", 3))
        assertNull("месяц — обычная подписка", full.chosenTerm("PLUS", 1))
        assertTrue(PlusStatus(checkoutOptions = listOf("gateway", "stripe")).stripeOffered)
    }
}
