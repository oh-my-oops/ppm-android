package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.state.GlobalEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The Assistant's state on this device, fed by HTTP and `assistant:*` events. */
class AssistantStoreTest {
    private fun cardJson(id: String, at: Long, status: String = "open", project: String = "web", kind: String = "needs_decision") =
        """{"id":"$id","kind":"$kind","projectName":"$project","sessionId":"m1","title":"T$id","body":"","payload":{},"status":"$status","okOffered":true,"createdAt":$at,"updatedAt":$at}"""

    private class Routes(val answers: Map<String, String>, val refusals: Map<String, String> = emptyMap()) : Dispatcher() {
        val asked = CopyOnWriteArrayList<String>()
        val bodies = CopyOnWriteArrayList<Pair<String, String>>()
        override fun dispatch(request: RecordedRequest): MockResponse {
            val line = "${request.method} ${request.target}"
            asked += line
            bodies += line to (request.body?.utf8() ?: "")
            refusals.keys.firstOrNull { line.startsWith(it) }?.let { return MockResponse.Builder().code(409).body(refusals.getValue(it)).build() }
            val key = answers.keys.firstOrNull { line.startsWith(it) }
            return key?.let { MockResponse.Builder().body("""{"ok":true,"data":${answers[it]}}""").build() } ?: MockResponse.Builder().code(404).build()
        }

        fun sent(path: String) = bodies.filter { it.first.endsWith(path) }.map { WireJson.parse(it.second) }
    }

    private fun withStore(
        answers: Map<String, String>,
        refusals: Map<String, String> = emptyMap(),
        block: suspend (AssistantStore, Routes) -> Unit,
    ) = runBlocking {
        val routes = Routes(answers, refusals)
        val server = MockWebServer()
        server.dispatcher = routes
        server.start()
        val job = Job()
        try {
            block(AssistantStore(ApiClient(server.url("/"), "t"), CoroutineScope(coroutineContext + job)), routes)
        } finally {
            job.cancel()
            server.close()
        }
    }

    private suspend fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("timed out waiting for $what")
            delay(10)
        }
    }

    private val base = mapOf(
        "GET /api/assistant/cards/open" to """{"cards":[${cardJson("w1", 2)}]}""",
        "GET /api/assistant/cards" to """{"cards":[${cardJson("c2", 5)},${cardJson("w1", 2)}],"nextBefore":2}""",
        "GET /api/assistant/waiting" to """{"total":1,"byProject":{"web":1}}""",
        "GET /api/assistant/managers" to """{"managers":[{"projectName":"web","projectPath":"/w","sessionId":"m1","providerId":"claude","phase":"idle","waiting":1}]}""",
        "GET /api/assistant/main-session" to """{"main":{"sessionId":"s-main","providerId":"codex"}}""",
        "GET /api/assistant/telegram" to """{"enabled":true,"running":true,"quietWhileInPpm":false,"chats":[]}""",
        "GET /api/assistant/settings" to """{"settings":{"persona":{"name":"Mia"},"default_provider":"claude"}}""",
    )

    @Test
    fun `everything is read once, and events keep it current`() = withStore(base) { store, _ ->
        store.start()
        waitFor("the first read") { store.view.value.let { it.cards != null && it.open != null && it.managers != null && it.mainLoaded && it.name != null } }
        val v = store.view.value
        assertEquals(listOf("c2", "w1"), v.cards!!.map { it.id })
        assertEquals("codex", v.main?.providerId)
        assertEquals("Mia", v.shortName)
        assertTrue(v.isManagerChat("m1"))
        assertFalse(v.isManagerChat("other"))

        // A card answered elsewhere leaves the waiting list and is replaced in the stream.
        store.handleEvent("assistant:card", WireJson.parse("""{"type":"assistant:card","card":${cardJson("w1", 2, status = "answered")}}"""))
        assertTrue(store.view.value.open!!.isEmpty())
        assertEquals("answered", store.view.value.cards!!.first { it.id == "w1" }.status)
        store.handleEvent("assistant:main_session_changed", WireJson.parse("""{"sessionId":null,"providerId":null}"""))
        assertNull(store.view.value.main)
        store.handleEvent("assistant:managers_changed", WireJson.parse("""{"managers":[]}"""))
        assertFalse(store.view.value.isManagerChat("m1"))
        store.handleEvent("assistant:telegram_quiet_changed", WireJson.parse("""{"on":true}"""))
        assertTrue(store.view.value.telegram!!.quietWhileInPpm)
    }

    @Test
    fun `a changed card without a known priority reads the waiting cards again`() = withStore(base) { store, routes ->
        store.start()
        waitFor("the waiting list") { store.view.value.open != null && store.view.value.cards != null }
        val before = routes.asked.count { it == "GET /api/assistant/cards/open" }
        store.handleEvent("assistant:card", WireJson.parse("""{"type":"assistant:card","card":${cardJson("w2", 3).replace(""""payload":{}""", """"payload":{"aboutTask":{"taskId":"t1","ref":"web/1"}}""")}}"""))
        waitFor("a second read") { routes.asked.count { it == "GET /api/assistant/cards/open" } == before + 1 }
    }

    @Test
    fun `counts that do not match the list read the waiting cards again, and a filter reloads the stream`() = withStore(base) { store, routes ->
        store.start()
        waitFor("the waiting list") { store.view.value.open != null && store.view.value.cards != null }
        val before = routes.asked.count { it == "GET /api/assistant/cards/open" }
        store.handleEvent("assistant:waiting_changed", WireJson.parse("""{"total":1,"byProject":{"web":1}}"""))
        assertEquals(before, routes.asked.count { it == "GET /api/assistant/cards/open" })
        store.handleEvent("assistant:waiting_changed", WireJson.parse("""{"total":3,"byProject":{"web":3}}"""))
        waitFor("a second read") { routes.asked.count { it == "GET /api/assistant/cards/open" } == before + 1 }
        assertEquals(3, store.view.value.waiting.total)

        var kept: String? = "unset"
        val filtered = AssistantStore(ApiClient("http://127.0.0.1:9/".toHttpUrl(), "t"), CoroutineScope(Job()), onFilterChanged = { kept = it })
        filtered.setFilter("web")
        assertEquals("web", kept)
        assertEquals("web", filtered.view.value.filter)
        assertNull(filtered.view.value.cards)
    }

    @Test
    fun `a decision set keeps its order, sends a pick and says so in one line, the card gone from the set`() = withStore(
        base + ("POST /api/assistant/cards/w1/ok" to """{"card":${cardJson("w1", 2, status = "answered")},"to":"manager"}"""),
    ) { store, routes ->
        store.start()
        waitFor("the waiting list") { store.view.value.open != null && store.view.value.cards != null }
        store.syncDecisionOrder()
        assertEquals(listOf("w1"), store.view.value.decisions.order)
        val w1 = store.view.value.open!!.single()
        store.pick(w1, DecisionAnswer.Ok(null))
        var left = false
        store.sendOne(w1) { left = true }
        waitFor("the send") { store.view.value.decisions.flash != null }
        assertTrue(routes.asked.contains("POST /api/assistant/cards/w1/ok"))
        val d = store.view.value.decisions
        assertEquals(SetFlash(sent = true, text = "Sent “Tw1”: OK — go ahead"), d.flash)
        assertTrue(left)
        assertTrue(d.sending.isEmpty())
        assertTrue(d.picks.isEmpty())
        assertTrue(store.view.value.open!!.isEmpty())
        store.clearFlash()
        assertNull(store.view.value.decisions.flash)
    }

    @Test
    fun `a decision answered elsewhere leaves the set at once and takes its pick with it`() = withStore(
        base + ("GET /api/assistant/cards/open" to """{"cards":[${cardJson("w1", 2)},${cardJson("w2", 3)}]}"""),
    ) { store, _ ->
        store.start()
        waitFor("the waiting list") { store.view.value.open?.size == 2 && store.view.value.cards != null }
        store.syncDecisionOrder()
        val (w1, w2) = store.view.value.open!!
        store.pick(w1, DecisionAnswer.Ok(null))
        store.pick(w2, DecisionAnswer.Ok(null))
        // Answered on Telegram: the event takes it off the waiting list.
        store.handleEvent("assistant:card", WireJson.parse("""{"type":"assistant:card","card":${cardJson("w1", 2, status = "answered")}}"""))
        store.syncDecisionOrder()
        val d = store.view.value.decisions
        assertEquals(listOf("w2"), d.order)
        assertEquals(setOf("w2"), d.picks.keys)
        assertNull(d.flash)
        assertEquals(listOf("w2"), decisionTabs(d.order, store.view.value.open!!, d.sending) { true }.map { it.id })
    }

    @Test
    fun `assistant events reach their listener with their type, and nothing else does`() {
        val events = GlobalEvents(ApiClient("http://127.0.0.1:9/".toHttpUrl(), "t"), CoroutineScope(Job()))
        val seen = mutableListOf<String>()
        val off = events.onAssistantEvent { type, _ -> seen += type }
        events.handle(WireJson.parse("""{"type":"assistant:card","card":{}}"""))
        events.handle(WireJson.parse("""{"type":"memory:changed"}"""))
        off()
        events.handle(WireJson.parse("""{"type":"assistant:waiting_changed"}"""))
        assertEquals(listOf("assistant:card"), seen)
    }

    @Test
    fun `a reply from a card's own bar leaves the Assistant's reply target alone, and a refusal says why`() = withStore(
        base + ("POST /api/assistant/cards/w1/reply" to """{"card":""" + cardJson("w1", 2, status = "answered") + ""","to":"manager"}"""),
    ) { store, routes ->
        store.start()
        waitFor("the waiting list") { store.view.value.open != null }
        val w1 = store.view.value.open!!.single()
        val other = w1.copy(id = "c9")
        store.replyTo(other)
        val sent = store.sendReplyTo(w1, "go on", force = false)
        assertTrue(sent is SendOutcome.Sent)
        assertTrue(routes.asked.contains("POST /api/assistant/cards/w1/reply"))
        assertEquals("c9", store.view.value.replyTarget?.id)
        assertTrue(store.view.value.open!!.isEmpty())
        val refused = store.sendReplyTo(other, "again", force = false)
        assertTrue(refused is SendOutcome.Failed)
        assertEquals("c9", store.view.value.replyTarget?.id)
    }

    @Test
    fun `a reply to a report already read goes at once, forced, and one that still waits is not`() = withStore(
        base + ("POST /api/assistant/cards/o1/reply" to """{"card":null,"to":"manager"}"""),
    ) { store, routes ->
        fun report(status: String) = dev.ohmyoops.ppm.protocol.AssistantCard.from(WireJson.parse(cardJson("o1", 1, status = status, kind = "done")))!!
        store.sendReplyTo(report("dismissed"), "again", force = false)
        store.sendReplyTo(report("open"), "first", force = false)
        assertEquals(listOf(true, false), routes.sent("/o1/reply").map { """"force":true""" in it.toString() })
    }

    @Test
    fun `a report answered meanwhile is sent again with no question, a withdrawn one asks`() {
        fun refusal(card: String) = mapOf("POST /api/assistant/cards/o1/reply" to """{"ok":false,"error":"confirm","question":"Send anyway?","data":{"question":"Send anyway?","card":$card}}""")
        val answered = cardJson("o1", 1, status = "answered", kind = "done")
        val withdrawn = cardJson("o1", 1, status = "dismissed", kind = "done").replace(""""payload":{}""", """"payload":{},"answer":{"by":"assistant","channel":"ppm","at":2,"withdrawn":{"reason":"r"}}""")
        val open = dev.ohmyoops.ppm.protocol.AssistantCard.from(WireJson.parse(cardJson("o1", 1, kind = "done")))!!
        withStore(base, refusal(answered)) { store, routes ->
            store.sendReplyTo(open, "go on", force = false)
            assertEquals(listOf(false, true), routes.sent("/o1/reply").map { """"force":true""" in it.toString() })
        }
        withStore(base, refusal(withdrawn)) { store, routes ->
            val out = store.sendReplyTo(open, "go on", force = false)
            assertTrue(out is SendOutcome.Confirm)
            assertEquals(1, routes.sent("/o1/reply").size)
        }
    }

    @Test
    fun `a held change of an org rules layer is decided at that layer, a manager's own through its project`() = withStore(
        base + mapOf("POST /api/org/rules/layer/decision" to """{"layer":null}""", "POST /api/assistant/managers/web/rules/decision" to "{}"),
    ) { store, routes ->
        fun card(payload: String) = dev.ohmyoops.ppm.protocol.AssistantCard.from(
            WireJson.parse("""{"id":"r1","kind":"rules_change","projectName":"web","sessionId":"m1","title":"T","body":"","payload":$payload,"status":"open","okOffered":false,"createdAt":1,"updatedAt":1}"""),
        )!!
        val layered = card("""{"rulesHash":"h1","rulesScope":{"kind":"self","id":"s1"}}""")
        assertEquals(dev.ohmyoops.ppm.protocol.CardRulesScope("self", "s1"), layered.payload.rulesScope)
        assertNull(store.decideRules(layered, approve = true))
        assertTrue(routes.asked.contains("POST /api/org/rules/layer/decision"))
        assertNull(store.decideRules(card("""{"rulesHash":"h2"}"""), approve = false))
        assertTrue(routes.asked.contains("POST /api/assistant/managers/web/rules/decision"))
        assertEquals("This change can only be decided in Settings.", store.decideRules(card("{}"), approve = true))
    }

    /** The server's card pages: newest first, `before` exclusive, `nextBefore` the oldest sent. */
    private class PagedCards(var cards: List<Pair<String, Long>>) : Dispatcher() {
        val asked = CopyOnWriteArrayList<String>()
        override fun dispatch(request: RecordedRequest): MockResponse {
            val url = request.url
            asked += "${request.method} ${request.target}"
            if (url.encodedPath != "/api/assistant/cards") return MockResponse.Builder().body("""{"ok":true,"data":{}}""").build()
            val limit = url.queryParameter("limit")!!.toInt()
            val before = url.queryParameter("before")?.toLong() ?: Long.MAX_VALUE
            val all = cards.sortedByDescending { it.second }.filter { it.second < before }
            val page = all.take(limit)
            val next = if (all.size > limit) page.last().second.toString() else "null"
            val body = page.joinToString(",") { (id, at) -> """{"id":"$id","kind":"done","projectName":"web","title":"T$id","body":"","payload":{},"status":"info","createdAt":$at,"updatedAt":$at}""" }
            return MockResponse.Builder().body("""{"ok":true,"data":{"cards":[$body],"nextBefore":$next}}""").build()
        }
    }

    @Test
    fun `a reconnect reads the cards back to the oldest loaded one, never fewer and never older`() = runBlocking {
        val routes = PagedCards((0 until 400).map { "c$it" to 10_000L + it * 10 })
        val server = MockWebServer()
        server.dispatcher = routes
        server.start()
        val job = Job()
        try {
            val store = AssistantStore(ApiClient(server.url("/"), "t"), CoroutineScope(coroutineContext + job))
            store.start()
            waitFor("the first page") { store.view.value.cards?.size == 30 }
            repeat(4) { i ->
                store.loadEarlier()
                waitFor("page ${i + 2}") { store.view.value.cards?.size == 30 * (i + 2) && !store.view.value.loadingEarlier }
            }
            val loaded = store.view.value.cards!!.map { it.id }
            val nextBefore = store.view.value.nextBefore
            // While the socket was down: a new card.
            routes.cards = routes.cards + ("c400" to 20_000L)
            val sizes = CopyOnWriteArrayList<Int>()
            val watch = launch(job) { store.view.collect { sizes += it.cards?.size ?: 0 } }
            routes.asked.clear()
            store.refresh()
            waitFor("the resync") { store.view.value.cards?.firstOrNull()?.id == "c400" }
            watch.cancel()
            assertEquals(listOf("c400") + loaded, store.view.value.cards!!.map { it.id })
            assertTrue("never fewer than were loaded: $sizes", sizes.none { it < 150 })
            assertEquals(nextBefore, store.view.value.nextBefore)
            assertEquals(2, routes.asked.count { it.startsWith("GET /api/assistant/cards?") && it.contains("limit=100") })
            assertTrue(routes.asked.none { it.startsWith("GET /api/assistant/cards?") && it.contains("limit=30") })
        } finally {
            job.cancel()
            server.close()
        }
    }

    private fun asking(id: String, payload: String) =
        """{"id":"$id","kind":"needs_decision","projectName":"web","sessionId":"m1","title":"T$id","body":"","payload":$payload,"status":"open","okOffered":true,"createdAt":1,"updatedAt":1}"""

    private fun waiting(vararg cards: String) =
        base + ("GET /api/assistant/cards/open" to """{"cards":[${cards.joinToString(",")}]}""")

    private suspend fun AssistantStore.open(): List<AssistantCard> {
        start()
        waitFor("the waiting list") { view.value.open != null && view.value.cards != null }
        syncDecisionOrder()
        return view.value.open!!
    }

    private val wipe = """{"rev":3,"options":[{"id":"a","label":"Wipe","irreversible":true},{"id":"b","label":"Keep"}]}"""
    private val cannotUndo = "This cannot be undone. “Wipe”: deletes the branch"
    private fun unconfirmed(id: String) =
        """{"ok":false,"error":"confirm_irreversible","data":{"question":"$cannotUndo","card":${asking(id, wipe)}}}"""

    @Test
    fun `every press names the version of the card it answers`() = waiting(
        asking("w1", wipe),
        asking("w2", """{"rev":2,"draft":{"to":"api","text":"go","sha256":"h"}}"""),
    ).let { routes ->
        withStore(routes) { store, server ->
            val (w1, w2) = store.open()
            store.choose(w1, "b")
            store.ok(w2)
            store.dismiss(w1)
            store.dismissDecision(w2)
            assertEquals(3, server.sent("/w1/choose").single()["rev"].int)
            assertEquals(2, server.sent("/w2/ok").single()["rev"].int)
            assertEquals(3, server.sent("/w1/dismiss").single()["rev"].int)
            assertEquals(2, server.sent("/w2/dismiss").single()["rev"].int)
        }
    }

    @Test
    fun `the first press of a choice that cannot be undone only asks, and yes confirms that version`() =
        withStore(waiting(asking("w1", wipe)), mapOf("POST /api/assistant/cards/w1/choose" to unconfirmed("w1"))) { store, server ->
            val w1 = store.open().single()
            store.pick(w1, DecisionAnswer.Choose("a"))
            store.sendOne(w1)
            waitFor("the question") { store.view.value.decisions.confirms["w1"] == cannotUndo }
            assertNull(server.sent("/w1/choose").single()["confirmed"])
            store.sendOne(w1, confirmAge = true)
            waitFor("the second press") { server.sent("/w1/choose").size == 2 }
            val yes = server.sent("/w1/choose").last()
            assertEquals(true, yes["confirmed"].bool)
            assertEquals(3, yes["rev"].int)
        }

    @Test
    fun `a single card's choice hands back the question, and only the yes says confirmed`() =
        withStore(waiting(asking("w1", wipe)), mapOf("POST /api/assistant/cards/w1/choose" to unconfirmed("w1"))) { store, server ->
            val w1 = store.open().single()
            val first = store.choose(w1, "a")
            assertEquals(cannotUndo, (first as SendOutcome.Confirm).question)
            store.choose(w1, "a", confirmed = true)
            val sent = server.sent("/w1/choose")
            assertNull(sent.first()["confirmed"])
            assertEquals(true, sent.last()["confirmed"].bool)
        }

    @Test
    fun `send all never confirms what cannot be undone`() = withStore(
        waiting(asking("w1", wipe), asking("w2", """{"rev":1,"options":[{"id":"x","label":"X"}]}""")) +
            ("POST /api/assistant/cards/w2/choose" to """{"card":${cardJson("w2", 1, status = "answered")}}"""),
        mapOf("POST /api/assistant/cards/w1/choose" to unconfirmed("w1")),
    ) { store, server ->
        val (w1, w2) = store.open()
        store.pick(w1, DecisionAnswer.Choose("a"))
        store.pick(w2, DecisionAnswer.Choose("x"))
        store.sendAll(listOf(w1, w2))
        waitFor("the send") { store.view.value.decisions.flash != null }
        assertEquals(cannotUndo, store.view.value.decisions.confirms["w1"])
        assertNull(server.sent("/w1/choose").single()["confirmed"])
        assertNull(server.sent("/w2/choose").single()["confirmed"])
    }

    @Test
    fun `a held glossary or child rules edit is decided by its own file`() = withStore(
        waiting(
            asking("g", """{"rulesHash":"h1","rulesScope":{"kind":"glossary","id":"web"}}"""),
            asking("c", """{"rulesHash":"h2","rulesScope":{"kind":"child_rules","id":"web"}}"""),
        ) + mapOf(
            "POST /api/assistant/managers/web/glossary/decision" to "{}",
            "POST /api/assistant/managers/web/child-rules/decision" to "{}",
        ),
    ) { store, server ->
        val (glossary, childRules) = store.open()
        assertNull(store.decideRules(glossary, approve = true))
        assertNull(store.decideRules(childRules, approve = false))
        assertTrue("POST /api/assistant/managers/web/glossary/decision" in server.asked)
        assertTrue("POST /api/assistant/managers/web/child-rules/decision" in server.asked)
    }

    @Test
    fun `several choices ask once for the whole set, and only the yes says confirmed`() {
        val several = """{"rev":5,"multiple":true,"options":[{"id":"a","label":"Wipe","irreversible":true},{"id":"b","label":"Keep"}]}"""
        val question = """{"ok":false,"error":"confirm_irreversible","data":{"question":"$cannotUndo","card":${asking("w1", several)}}}"""
        withStore(waiting(asking("w1", several)), mapOf("POST /api/assistant/cards/w1/choose" to question)) { store, server ->
            val w1 = store.open().single()
            store.pick(w1, DecisionAnswer.ChooseMany(listOf("a", "b")))
            store.sendOne(w1)
            waitFor("the question") { store.view.value.decisions.confirms["w1"] == cannotUndo }
            val first = server.sent("/w1/choose").single()
            assertNull(first["confirmed"])
            assertNull(first["optionId"])
            assertEquals("""["a","b"]""", first["optionIds"].toString())
            store.pick(w1, DecisionAnswer.ChooseMany(listOf("b")))
            assertNull(store.view.value.decisions.confirms["w1"])
            val again = store.chooseMany(w1, listOf("a", "b"), confirmed = true)
            assertTrue(again is SendOutcome.Confirm)
            assertEquals(true, server.sent("/w1/choose").last()["confirmed"].bool)
        }
    }

    private fun snoozedJson(id: String, until: Long) = cardJson(id, 1).dropLast(1) + ""","snoozedUntil":$until}"""

    private fun owing(id: String, asked: Long) = cardJson(id, 1, status = "answered").dropLast(1) +
        ""","replyRequests":[{"id":"r$id","cardId":"$id","state":"pending","reply":"why?","createdAt":$asked,"updatedAt":$asked}]}"""

    private fun sideLists(snoozed: String, awaiting: String) = mapOf(
        "GET /api/assistant/cards/open?snoozed=1" to """{"cards":[$snoozed],"zone":"Asia/Ho_Chi_Minh"}""",
        "GET /api/assistant/cards/open?awaiting=1" to """{"cards":[$awaiting]}""",
    ) + base

    private fun AssistantStore.cardEvent(card: String) =
        handleEvent("assistant:card", WireJson.parse("""{"type":"assistant:card","card":$card}"""))

    @Test
    fun `the snoozed and answered-but-waiting lists are read once and follow card events`() =
        withStore(sideLists(snoozedJson("s2", 900) + "," + snoozedJson("s1", 500), owing("a1", 3))) { store, server ->
            fun awaitingReads() = server.asked.count { it.endsWith("?awaiting=1") }
            store.start()
            waitFor("both lists") { store.view.value.let { it.snoozed.size == 2 && it.awaiting.size == 1 && it.open != null } }
            assertEquals(listOf("s1", "s2"), store.view.value.snoozed.map { it.id })
            assertEquals("Asia/Ho_Chi_Minh", store.view.value.snoozeZone)

            store.cardEvent(snoozedJson("w1", 700))
            assertEquals(listOf("s1", "w1", "s2"), store.view.value.snoozed.map { it.id })
            store.cardEvent(cardJson("w1", 2))
            assertEquals(listOf("s1", "s2"), store.view.value.snoozed.map { it.id })

            store.cardEvent(owing("a0", 1))
            assertEquals(listOf("a0", "a1"), store.view.value.awaiting.map { it.id })

            // The manager's answer is a new card that only names the old one: the list is read again.
            val before = awaitingReads()
            store.cardEvent(cardJson("n1", 9).replace("\"payload\":{}", "\"payload\":{\"replyTo\":{\"cardId\":\"a1\",\"replyId\":\"ra1\"}}"))
            waitFor("the list read again") { awaitingReads() > before }
        }

    @Test
    fun `a side list that cannot be read again keeps the cards it had`() {
        val refusals = ConcurrentHashMap<String, String>()
        withStore(sideLists(snoozedJson("s1", 500), owing("a1", 3)), refusals) { store, server ->
            fun reads(of: String) = server.asked.count { it.endsWith(of) }
            store.start()
            waitFor("both lists") { store.view.value.let { it.snoozed.size == 1 && it.awaiting.size == 1 } }
            refusals["GET /api/assistant/cards/open?snoozed=1"] = """{"ok":false,"error":"busy"}"""
            refusals["GET /api/assistant/cards/open?awaiting=1"] = """{"ok":false,"error":"busy"}"""
            store.refresh()
            waitFor("both asked again") { reads("?snoozed=1") == 2 && reads("?awaiting=1") == 2 }
            delay(200)
            assertEquals(listOf("s1"), store.view.value.snoozed.map { it.id })
            assertEquals("Asia/Ho_Chi_Minh", store.view.value.snoozeZone)
            assertEquals(listOf("a1"), store.view.value.awaiting.map { it.id })
        }
    }

    @Test
    fun `a card event while the waiting list is being read has it read again`() = runBlocking {
        val release = CountDownLatch(1)
        val reads = AtomicInteger()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.target != "/api/assistant/cards/open") return MockResponse.Builder().code(404).build()
                val n = reads.incrementAndGet()
                if (n == 1) release.await(3, TimeUnit.SECONDS)
                val cards = if (n == 1) cardJson("w1", 2) else cardJson("w1", 2) + "," + cardJson("w2", 3)
                return MockResponse.Builder().body("""{"ok":true,"data":{"cards":[$cards]}}""").build()
            }
        }
        server.start()
        val job = Job()
        try {
            val store = AssistantStore(ApiClient(server.url("/"), "t"), CoroutineScope(coroutineContext + job))
            store.start()
            waitFor("the first read") { reads.get() == 1 }
            store.cardEvent(cardJson("w2", 3))
            release.countDown()
            waitFor("the list read again") { store.view.value.open?.size == 2 }
        } finally {
            job.cancel()
            server.close()
        }
    }

    @Test
    fun `a list the server answers with other cards keeps only its own kind`() = withStore(base) { store, server ->
        store.start()
        waitFor("the reads") { server.asked.count { it.contains("/cards/open?") } == 2 && store.view.value.open != null }
        delay(100)
        assertTrue(store.view.value.snoozed.isEmpty())
        assertTrue(store.view.value.awaiting.isEmpty())
    }
}

