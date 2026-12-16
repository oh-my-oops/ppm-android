package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ppm/171 package 3: card follow-up rounds, the working chat, `open_for_user`, `tabs_request` and deferred cards on the wire. */
class AssistantFollowUpsAndTabsWireTest {
    private fun json(text: String) = WireJson.parse(text)

    // Follow-up rounds and the working chat

    @Test fun `a card reads every follow-up round and keeps only known states`() {
        val card = AssistantCard.from(
            json(
                """{"id":"c1","kind":"approval","status":"answered",
                "followUp":{"text":"old","truncated":false,"at":1,"newCards":[]},
                "followUps":[
                  {"id":"card-a","text":"Done.","truncated":false,"at":10,"newCards":[],"reply":"go","repliedAt":9},
                  {"id":"card-b","text":"","truncated":false,"at":0,"newCards":[],"reply":"and this?","state":"waiting"},
                  {"text":"","truncated":false,"at":0,"newCards":[],"state":"exploded"}
                ],
                "openChat":{"sessionId":"s9","providerId":"codex","title":"Fix login","via":"task","taskRef":"ppm/12"}}""",
            ),
        )!!
        assertEquals(3, card.followUps.size)
        assertEquals(card.followUps, card.followUpRounds)
        assertEquals("card-a", card.followUps[0].id)
        assertEquals(9L, card.followUps[0].repliedAt)
        assertNull(card.followUps[0].state)
        assertEquals("waiting", card.followUps[1].state)
        // A state this app does not know reads as answered, as the web's narrowing does.
        assertNull(card.followUps[2].state)
        assertEquals(CardOpenChat("s9", "codex", "Fix login", "task", "ppm/12"), card.openChat)
        assertEquals("Working on ppm/12", card.openChat!!.caption)
    }

    @Test fun `an older card falls back to its one follow-up and a chat without an id is no chat`() {
        val card = AssistantCard.from(
            json("""{"id":"c2","kind":"approval","status":"answered","followUp":{"text":"ok","truncated":false,"at":1,"newCards":[]},"openChat":{"title":"x"}}"""),
        )!!
        assertEquals(listOf("ok"), card.followUpRounds.map { it.text })
        assertNull(card.openChat)
        assertEquals("About", CardOpenChat("s", "claude", "t", "chat").caption)
        assertEquals("About", CardOpenChat("s", "claude", "t", "task", null).caption)
        assertEquals(CardOpenChat("s", "claude", "", "chat"), CardOpenChat.from(json("""{"sessionId":"s"}""")))
    }

    // open_for_user

    @Test fun `open_for_user reads a chat or a file and drops anything else`() {
        assertEquals(
            UserOpenRequest.Chat("req-12345", "app", "s1", "claude", "Fix login"),
            UserOpenRequest.from(json("""{"type":"user_open","requestId":"req-12345","projectName":"app","kind":"chat","sessionId":"s1","providerId":"claude","title":"Fix login"}""")),
        )
        assertEquals(
            UserOpenRequest.File("req-12345", "app", "src/a.ts"),
            UserOpenRequest.from(json("""{"type":"user_open","requestId":"req-12345","projectName":"app","kind":"file","filePath":"src/a.ts"}""")),
        )
        val bad = listOf(
            """{"type":"user_open","requestId":"short","projectName":"app","kind":"file","filePath":"a"}""",
            """{"type":"user_open","requestId":"req 12345","projectName":"app","kind":"file","filePath":"a"}""",
            """{"type":"user_open","requestId":"req-12345","projectName":"","kind":"file","filePath":"a"}""",
            """{"type":"user_open","requestId":"req-12345","projectName":"app","kind":"file","filePath":""}""",
            """{"type":"user_open","requestId":"req-12345","projectName":"app","kind":"chat","sessionId":"s1","providerId":"claude"}""",
            """{"type":"user_open","requestId":"req-12345","projectName":"app","kind":"url","url":"https://x"}""",
            """{"type":"tab_open","requestId":"req-12345","projectName":"app","kind":"file","filePath":"a"}""",
        )
        for (b in bad) assertNull(b, UserOpenRequest.from(json(b)))
    }

    @Test fun `open_for_user answers with its id, and an error only when it failed`() {
        assertEquals(
            json("""{"type":"user_open_result","requestId":"req-12345","ok":true}"""),
            json(UserOpenRequest.result("req-12345", true, "ignored")),
        )
        assertEquals(
            json("""{"type":"user_open_result","requestId":"req-12345","ok":false,"error":"No such project"}"""),
            json(UserOpenRequest.result("req-12345", false, "No such project")),
        )
        assertEquals(json("""{"type":"user_open_result","requestId":"r","ok":false}"""), json(UserOpenRequest.result("r", false, "")))
    }

    // tabs_request / tabs_result

    @Test fun `tabs_request reaches the chat as a frame, list or close`() {
        assertEquals(
            ChatFrame.Tabs(TabsRequest("t1", "list")),
            ChatFrame.from(json("""{"type":"tabs_request","requestId":"t1","op":"list"}""")),
        )
        assertEquals(
            TabsRequest("t2", "close", listOf("a", "b"), setOf("term-1"), setOf("s1", "__new__:a")),
            TabsRequest.from(json("""{"type":"tabs_request","requestId":"t2","op":"close","tabIds":["a","b"],"busyTerminals":["term-1"],"drafts":["s1","__new__:a"]}""")),
        )
        // Close without its ids, a non-string id, an unknown op or no id: nothing to answer.
        assertNull(TabsRequest.from(json("""{"type":"tabs_request","requestId":"t3","op":"close"}""")))
        assertNull(TabsRequest.from(json("""{"type":"tabs_request","requestId":"t3","op":"close","tabIds":["a",1]}""")))
        assertNull(TabsRequest.from(json("""{"type":"tabs_request","requestId":"t3","op":"open"}""")))
        assertNull(TabsRequest.from(json("""{"type":"tabs_request","requestId":"","op":"list"}""")))
    }

    @Test fun `tabs_result carries the device and each outcome`() {
        val device = TabsDevice("PPM app on Android", "phone")
        val tabs = JsonArray(listOf(buildJsonObject { put("id", "a") }))
        assertEquals(
            json("""{"type":"tabs_result","requestId":"t1","ok":true,"device":{"label":"PPM app on Android","layout":"phone"},"currentProject":"app","tabs":[{"id":"a"}],"truncated":"2 more"}"""),
            TabsResult.Listed("t1", device, "app", tabs, "2 more").json,
        )
        assertEquals(
            json("""{"type":"tabs_result","requestId":"t1","ok":true,"device":{"label":"PPM app on Android","layout":"phone"},"currentProject":null,"tabs":[]}"""),
            TabsResult.Listed("t1", device, null, JsonArray(emptyList())).json,
        )
        assertEquals(
            json(
                """{"type":"tabs_result","requestId":"t2","ok":true,"device":{"label":"PPM app on Android","layout":"phone"},
                "results":[{"tabId":"a","outcome":"closed"},{"tabId":"b","outcome":"skipped","reason":"It has a draft message that was not sent."},{"tabId":"c","outcome":"not_found"}]}""",
            ),
            TabsResult.Closed(
                "t2",
                device,
                listOf(TabCloseResult("a", "closed"), TabCloseResult("b", "skipped", "It has a draft message that was not sent."), TabCloseResult("c", "not_found")),
            ).json,
        )
        assertEquals(json("""{"type":"tabs_result","requestId":"t3","ok":false,"error":"No"}"""), TabsResult.Failed("t3", "No").json)
    }

    // Deferred cards

    @Test fun `a deferred card reads its session tool card and times`() {
        val card = DeferredApproval.from(
            json(
                """{"id":"d1","sessionId":"s1","projectName":"app","createdAt":1000,"expiresAt":90000,
                "input":{"kind":"schedule","action":"propose_script","summary":{"headline":"Run nightly.ts every night","facts":[],"body":{"label":"Script","text":"console.log(1)","format":"code"}}}}""",
            ),
        )!!
        assertEquals("d1", card.id)
        assertEquals("s1", card.sessionId)
        assertEquals(1000L, card.createdAt)
        assertEquals(90000L, card.expiresAt)
        assertTrue(card.input is SessionCollabApprovalInput.Schedule)
        // A card this app cannot draw is left out rather than shown empty.
        assertNull(DeferredApproval.from(json("""{"id":"d2","input":{"kind":"unknown"}}""")))
        assertNull(DeferredApproval.from(json("""{"id":"d3"}""")))
        assertEquals("deferred-approvals:changed", DeferredApproval.CHANGED_EVENT)
    }
}
