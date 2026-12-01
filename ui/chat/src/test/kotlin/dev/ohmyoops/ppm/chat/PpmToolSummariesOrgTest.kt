package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `ppm-tool-summaries-org.test.ts`, case by case: the agent org chart's tool cards and `create_session` with a role. */
class PpmToolSummariesOrgTest {
    private fun claude(tool: String) = "mcp__ppm-sessions__$tool"
    private fun codex(tool: String) = "ppm_sessions:$tool"

    private fun summary(name: String, input: String, output: String? = null, isError: Boolean = false) =
        ppmToolSummary(name, WireJson.parse(input), output, isError)

    private fun noNull(s: PpmToolSummary?) {
        assertNotNull(s)
        assertTrue(s!!.label.isNotBlank())
        assertFalse(s.toString(), listOfNotNull(s.label, s.detail, s.badge).any { it.contains("null") || it.contains("undefined") })
    }

    private val proposeInput = """{"scope":"self","text":"- never force push","reason":"safer"}"""

    @Test
    fun `org_rules_propose - cautious lines were added, with the layer and how many`() {
        val out = """{"applied":true,"layer":"Own","lines":2,"note":"PPM checked these lines."}"""
        for (name in listOf(claude("org_rules_propose"), codex("org_rules_propose"))) {
            assertEquals(PpmToolSummary("Added rules", "Own", "2 lines"), summary(name, proposeInput, out))
        }
    }

    @Test
    fun `org_rules_propose - how many lines a change in force added and removed`() {
        val added = """{"applied":true,"layer":"Own","added":3,"removed":0,"note":"In force."}"""
        assertEquals(PpmToolSummary("Added rules", "Own", "3 lines"), summary(claude("org_rules_propose"), proposeInput, added))
        val rewritten = """{"applied":true,"layer":"Own","added":1,"removed":2,"note":"In force."}"""
        assertEquals(PpmToolSummary("Changed rules", "Own", "+1 −2"), summary(claude("org_rules_propose"), proposeInput, rewritten))
    }

    @Test
    fun `org_rules_propose - which new duty lines wait for the user when the rest is in force`() {
        val out = """{"applied":true,"held":true,"layer":"Project alpha","reason":"duty","waiting":["- run x","- post y"],"added":1,"removed":0}"""
        assertEquals(PpmToolSummary("Changed rules", "Project alpha", "2 lines wait for the user"), summary(claude("org_rules_propose"), proposeInput, out))
    }

    @Test
    fun `org_member_update - an agent archived, while it runs and once it is done`() {
        val args = """{"session":"agent-1","archive":true}"""
        val running = summary(claude("org_member_update"), args)
        assertEquals("Archive agent", running?.label)
        assertEquals(PpmToolSessionLink("agent-1"), running?.session)
        val out = """{"updated":true,"agent":{"session":"agent-1","title":"Reviewer","changed":["Archived"]}}"""
        assertEquals(
            PpmToolSummary("Archived agent", "“Reviewer”", session = PpmToolSessionLink("agent-1")),
            summary(claude("org_member_update"), args, out),
        )
    }

    @Test
    fun `org_rules_propose - a held change waits for the user`() {
        val out = """{"applied":false,"held":true,"layer":"Project alpha","reason":"relaxes_or_unclear","note":"Not in force."}"""
        assertEquals(PpmToolSummary("Proposed a rule change", "Project alpha", "waits for the user"), summary(claude("org_rules_propose"), proposeInput, out))
    }

    @Test
    fun `org_rules_propose - Codex's wrapped arguments while it runs, and a refusal from the input alone`() {
        assertEquals(
            PpmToolSummary("Propose rules", "its own rules"),
            summary(codex("org_rules_propose"), """{"server":"ppm_sessions","tool":"org_rules_propose","arguments":$proposeInput}"""),
        )
        val refused = summary(claude("org_rules_propose"), """{"scope":"global","text":"- x","reason":"r"}""", "The global rules are the user's alone: no AI may propose a change to them.", true)
        assertEquals(PpmToolSummary("Propose rules", "global"), refused)
    }

    @Test
    fun `org_rules_propose - a no-change answer, and odd output`() {
        assertEquals("no change", summary(claude("org_rules_propose"), proposeInput, """{"applied":false,"layer":"Own","note":"That text changes nothing."}""")?.badge)
        for (odd in listOf("", "plain words", "[1,2]", """{"applied":"yes","layer":4,"lines":-1}""")) noNull(summary(claude("org_rules_propose"), proposeInput, odd))
        assertEquals(PpmToolSummary("Propose rules"), summary(claude("org_rules_propose"), """{"scope":7}"""))
    }

    private val memberInput = """{"session":"agent-1","title":"Release manager","icon":"git-merge"}"""

    @Test
    fun `org_member_update - which agent changed and which fields, opening its chat`() {
        val out = """{"updated":true,"agent":{"session":"agent-1","title":"Release manager","changed":["Title","Icon"]},"note":"The user allowed it."}"""
        for (name in listOf(claude("org_member_update"), codex("org_member_update"))) {
            assertEquals(
                PpmToolSummary("Changed agent", "“Release manager” · title, icon", session = PpmToolSessionLink("agent-1")),
                summary(name, memberInput, out),
            )
        }
    }

    @Test
    fun `org_member_update - what was asked while the card waits, and why it did not happen`() {
        assertEquals(
            PpmToolSummary("Change agent", "“Release manager” · title, icon", session = PpmToolSessionLink("agent-1")),
            summary(claude("org_member_update"), memberInput),
        )
        val denied = summary(claude("org_member_update"), memberInput, """{"done":false,"outcome":"denied","note":"The user said no."}""", true)
        assertEquals("Change agent", denied?.label)
        assertEquals("denied", denied?.badge)
        val stale = summary(claude("org_member_update"), """{"session":"agent-1","superior":null}""", """{"done":false,"outcome":"stale"}""", true)
        assertEquals("stale", stale?.badge)
        assertEquals("superior", stale?.detail)
    }

    @Test
    fun `org_member_update - a plain refusal falls back to the input, odd output never shows null`() {
        val refusal = summary(claude("org_member_update"), memberInput, "That chat is not an active agent of a team.", true)
        assertEquals("Change agent", refusal?.label)
        assertEquals(PpmToolSessionLink("agent-1"), refusal?.session)
        for (odd in listOf("", "{", """{"updated":true}""", """{"updated":true,"agent":{"session":3,"changed":"x"}}""", """{"agent":null}""")) {
            noNull(summary(claude("org_member_update"), memberInput, odd))
        }
        assertEquals(PpmToolSummary("Change agent"), summary(claude("org_member_update"), "{}"))
    }

    private val overviewText = listOf(
        "Agent org chart. Root: PPM Assistant (session a1).",
        "",
        "Project alpha",
        "Departments: Review",
        "1. Manager · working · session mgr",
        "   reports to PPM Assistant · 0 rule lines",
        "2. PR reviewer · idle · session rev",
        "   reports to Manager · department Review · 3 rule lines",
        "  └ 3. Tester · idle · session tst",
    ).joinToString("\n")

    @Test
    fun `org_overview - counts the agents it listed under either provider's name`() {
        for (name in listOf("mcp__ppm-assistant__org_overview", "ppm_assistant:org_overview")) {
            assertEquals(PpmToolSummary("Showed agent team", "alpha", "3 agents"), summary(name, """{"project":"alpha"}""", overviewText))
        }
    }

    @Test
    fun `org_overview - no team, running, refused and odd output`() {
        val none = "The agent org chart has no agents yet: no project has a manager chat or an agent."
        assertEquals(PpmToolSummary("Showed agent team", null, "0 agents"), summary("mcp__ppm-assistant__org_overview", "{}", none))
        assertEquals(PpmToolSummary("Show agent team", "alpha"), summary("mcp__ppm-assistant__org_overview", """{"project":"alpha"}"""))
        assertEquals(PpmToolSummary("Show agent team"), summary("mcp__ppm-assistant__org_overview", "{}", "The agent org chart is turned off.", true))
        for (odd in listOf("", "{}", "null")) noNull(summary("mcp__ppm-assistant__org_overview", "{}", odd))
    }

    @Test
    fun `the chip is the team's for the org tools and nothing else's`() {
        assertEquals(PpmToolIcon.ORG, ppmToolIcon(claude("org_rules_propose")))
        assertEquals(PpmToolIcon.ORG, ppmToolIcon(claude("org_member_update")))
        assertEquals(PpmToolIcon.TASK, ppmToolIcon(claude("ppm_task_list")))
    }

    private val createInput = """{"title":"Mail","task":"Go through the inbox.","role":{"title":"Mail manager","department":"Ops","rules":"- never send without asking"}}"""

    @Test
    fun `create_session reads the role under both names, and leaves it out when there is none`() {
        val call = sessionCollabToolCall(claude("create_session"), WireJson.parse(createInput)) as SessionCollabToolCall.Create
        assertEquals(CollabCreateRole("Mail manager", "Ops", "- never send without asking"), call.role)
        val wrapped = sessionCollabToolCall(codex("create_session"), WireJson.parse("""{"server":"ppm_sessions","tool":"create_session","arguments":$createInput}""")) as SessionCollabToolCall.Create
        assertEquals("Mail manager", wrapped.role?.title)
        val plain = sessionCollabToolCall(claude("create_session"), WireJson.parse("""{"title":"Plain","task":"Do it."}""")) as SessionCollabToolCall.Create
        assertNull(plain.role)
    }

    @Test
    fun `create_session ignores a role that is not an object with a title`() {
        for (role in listOf("\"agent\"", "4", "null", "{}", """{"title":"  "}""", """{"title":7}""")) {
            val input = """{"title":"Mail","task":"Go.","role":$role}"""
            assertNull(role, (sessionCollabToolCall(claude("create_session"), WireJson.parse(input)) as SessionCollabToolCall.Create).role)
        }
    }

    @Test
    fun `create_session reads the agent and the note back from the answer`() {
        val answer = sessionCollabToolResult("""{"sessionId":"s1","title":"Mail","providerId":"claude","model":null,"agent":{"title":"Mail manager","icon":"send"},"note":"the agent exists, but its rules were not saved"}""")
        assertEquals("s1", answer?.sessionId)
        assertEquals("Mail manager", answer?.agentTitle)
        assertEquals("the agent exists, but its rules were not saved", answer?.note)
        val odd = sessionCollabToolResult("""{"sessionId":"s1","agent":"x","note":4}""")
        assertNull(odd?.agentTitle)
        assertNull(odd?.note)
    }
}
