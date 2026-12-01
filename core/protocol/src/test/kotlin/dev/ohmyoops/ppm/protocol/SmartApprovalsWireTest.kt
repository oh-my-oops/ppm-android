package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Per-project chat modes and Smart approvals on the wire (6b4ee8cfa, 78b676397, cf3e1959f, b3d65e4e6,
 * 0c97dd62d): a project's permission settings, `/chat/prepare`'s project mode, `permission_mode_changed`,
 * the judge's `auto_approved` and the greeting's marks, a card's hard limits, the `mode` card and a
 * create card's new fields, and Settings → Approvals' Bypass switch.
 */
class SmartApprovalsWireTest {
    private fun json(text: String) = WireJson.parse(text)

    @Test
    fun `a project's settings read its mode, Bypass approval, strictness and markers`() {
        val read = ProjectPermissions.from(
            json(
                """{"defaultPermissionMode":"acceptEdits","bypassApproval":{"at":"2026-11-20T08:00:00.000Z"},"approvalStrictness":"relaxed",
                "productionKeywords":[" prod ","PROD","",7,"live"],"productionHosts":["db.example.com"],"other":1}""",
            ),
        )
        assertEquals(
            ProjectPermissions("acceptEdits", "2026-11-20T08:00:00.000Z", ApprovalStrictness.RELAXED, listOf("prod", "live"), listOf("db.example.com")),
            read,
        )
        // An older server's settings, or values PPM does not know: the provider's default, balanced, nothing marked.
        assertEquals(ProjectPermissions(null, null), ProjectPermissions.from(json("{}")))
        val odd = ProjectPermissions.from(json("""{"defaultPermissionMode":"yolo","bypassApproval":{"at":""},"approvalStrictness":"loose","productionKeywords":"prod"}"""))
        assertEquals(ProjectPermissions(null, null), odd)
        assertEquals(ApprovalStrictness.BALANCED, ApprovalStrictness.DEFAULT)
    }

    @Test
    fun `markers split on commas and lose their blanks, and each mode has its name`() {
        assertEquals(listOf("prod", "live", "staging"), splitProductionMarkers("prod, live , ,staging"))
        assertEquals(emptyList<String>(), splitProductionMarkers(" , "))
        assertEquals(30, cleanProductionMarkers((1..40).map { "m$it" }).size)
        assertEquals(100, cleanProductionMarkers(listOf("x".repeat(150))).single().length)
        assertEquals(listOf("Plan mode", "Ask before edits", "Smart", "Bypass permissions"), CHAT_PERMISSION_MODES.map { CHAT_MODE_LABELS[it] })
        assertTrue(isChatPermissionMode("bypassPermissions"))
        assertFalse(isChatPermissionMode("auto"))
        assertFalse(isChatPermissionMode(null))
    }

    @Test
    fun `a new chat starts in the project's mode when it sets one, else the provider's`() {
        val settings = ChatPreparationSettings.from(json("""{"default_provider":"claude","providers":{"claude":{"permission_mode":"default"}}}"""))!!
        assertEquals("default", settings.newChatPermissionMode("claude"))
        assertNull(settings.newChatPermissionMode("codex"))
        assertEquals("bypassPermissions", settings.permissionMode("codex"))
        val project = ChatPreparationSettings.from(
            json("""{"default_provider":"claude","providers":{"claude":{"permission_mode":"default"}},"project_permission_mode":"bypassPermissions"}"""),
        )!!
        assertEquals("bypassPermissions", project.newChatPermissionMode("claude"))
        assertEquals("bypassPermissions", project.newChatPermissionMode("codex"))
        assertEquals("bypassPermissions", project.permissionMode("claude"))
    }

    @Test
    fun `a mode changed outside the tab is a frame of its own, and an empty one is not`() {
        assertEquals(ChatFrame.PermissionModeChanged("default"), ChatFrame.from(json("""{"type":"permission_mode_changed","sessionId":"s1","mode":"default"}""")))
        assertFalse(ChatFrame.from(json("""{"type":"permission_mode_changed","sessionId":"s1"}""")) is ChatFrame.PermissionModeChanged)
        assertFalse(ChatFrame.from(json("""{"type":"permission_mode_changed","mode":""}""")) is ChatFrame.PermissionModeChanged)
    }

    @Test
    fun `the judge's auto_approved names its call and why, and a rule's does not`() {
        val judge = ChatEvent.from(
            json("""{"type":"auto_approved","requestId":"q1","tool":"Bash","ruleId":"","label":"Smart approved","source":"judge","reason":"Runs tests","toolUseId":"tu-1"}"""),
        ) as ChatEvent.AutoApproved
        assertTrue(judge.byJudge)
        assertEquals("Runs tests", judge.reason)
        assertEquals("tu-1", judge.toolUseId)
        val rule = ChatEvent.from(json("""{"type":"auto_approved","requestId":"q2","tool":"Bash","ruleId":"r1","label":"Run `ls`"}""")) as ChatEvent.AutoApproved
        assertFalse(rule.byJudge)
        assertNull(rule.toolUseId)
        assertNull((ChatEvent.from(json("""{"type":"auto_approved","label":"x","toolUseId":""}""")) as ChatEvent.AutoApproved).toolUseId)
    }

    @Test
    fun `a greeting's AI-approved marks are read only when it sends them`() {
        val sent = ChatFrame.from(
            json(
                """{"type":"session_state","sessionId":"s1","phase":"idle","aiApproved":[{"toolUseId":"tu-1","tool":"Bash","reason":"Runs tests","requestId":"q1"},
                {"toolUseId":"","tool":"Bash"},{"tool":"Edit"},{"toolUseId":"tu-2","tool":"Edit"}]}""",
            ),
        ) as ChatFrame.SessionState
        assertEquals(
            listOf(AiApprovedMark("tu-1", "Bash", "Runs tests", "q1"), AiApprovedMark("tu-2", "Edit", "", "tu-2")),
            sent.state.aiApproved,
        )
        val none = ChatFrame.from(json("""{"type":"session_state","sessionId":"s1","phase":"idle"}""")) as ChatFrame.SessionState
        assertNull(none.state.aiApproved)
        val odd = ChatFrame.from(json("""{"type":"session_state","sessionId":"s1","phase":"idle","aiApproved":"x"}""")) as ChatFrame.SessionState
        assertEquals(emptyList<AiApprovedMark>(), odd.state.aiApproved)
    }

    @Test
    fun `a card lists the known hard limits it hits, with their names`() {
        val request = ApprovalRequest.from(
            json(
                """{"requestId":"r","tool":"Bash","input":{},"hardLimits":[{"category":"money","reason":"buys credits"},{"category":"weather","reason":"x"},
                {"category":"secrets"},{"category":"permissions","reason":"edits settings"}]}""",
            ),
        )!!
        assertEquals(listOf(HardLimitHit("money", "buys credits"), HardLimitHit("permissions", "edits settings")), request.hardLimits)
        assertEquals(listOf("Spends money", "Changes what an AI may do"), request.hardLimits.map { it.label })
        assertEquals(emptyList<HardLimitHit>(), ApprovalRequest.from(json("""{"requestId":"r","tool":"Bash","input":{},"hardLimits":{}}"""))!!.hardLimits)
    }

    @Test
    fun `the mode card names who asks and is answered once or not at all`() {
        val mode = SessionCollabApprovalInput.from(
            SESSION_COLLAB_APPROVAL,
            json(
                """{"kind":"mode","targetSessionId":"s1","targetTitle":"Fix","projectName":"app","providerId":"claude","fromMode":"default","toMode":"bypassPermissions",
                "askedBy":"manager","summary":{"headline":"Move Fix to Bypass"}}""",
            ),
        ) as SessionCollabApprovalInput.Mode
        assertEquals("The manager chat wants to give a chat more rights", mode.heading)
        assertEquals("bypassPermissions", mode.toMode)
        assertEquals(listOf(SessionCollabAnswer.ALLOW_ONCE, SessionCollabAnswer.DENY), mode.answers)
        val cli = SessionCollabApprovalInput.from(SESSION_COLLAB_APPROVAL, json("""{"kind":"mode","askedBy":"cli","summary":{"headline":"h"}}""")) as SessionCollabApprovalInput.Mode
        assertEquals("A ppm command wants to give a chat more rights", cli.heading)
        // No summary, no card.
        assertNull(SessionCollabApprovalInput.from(SESSION_COLLAB_APPROVAL, json("""{"kind":"mode","askedBy":"assistant"}""")))
    }

    @Test
    fun `a create card carries its mode, and more rights than its creator answer once`() {
        val plain = SessionCollabApprovalInput.from(
            SESSION_COLLAB_APPROVAL, json("""{"kind":"create","title":"T","providerId":"claude","task":"x","depth":1,"permissionMode":"acceptEdits"}"""),
        ) as SessionCollabApprovalInput.Create
        assertEquals("acceptEdits", plain.permissionMode)
        assertNull(plain.moreRightsThanCreator)
        assertEquals(SessionCollabAnswer.entries, plain.answers)
        val more = SessionCollabApprovalInput.from(
            SESSION_COLLAB_APPROVAL,
            json("""{"kind":"create","title":"T","providerId":"claude","task":"x","depth":1,"permissionMode":"bypassPermissions","moreRightsThanCreator":{"creatorMode":"plan"}}"""),
        ) as SessionCollabApprovalInput.Create
        assertEquals("plan", more.moreRightsThanCreator)
        assertEquals(listOf(SessionCollabAnswer.ALLOW_ONCE, SessionCollabAnswer.DENY), more.answers)
        val byAssistant = SessionCollabApprovalInput.from(
            SESSION_COLLAB_APPROVAL, json("""{"kind":"create","title":"T","providerId":"claude","task":"x","depth":1,"askedBy":"assistant","permissionMode":""}"""),
        ) as SessionCollabApprovalInput.Create
        assertNull(byAssistant.permissionMode)
        assertEquals(listOf(SessionCollabAnswer.ALLOW_ONCE, SessionCollabAnswer.DENY), byAssistant.answers)
    }

    @Test
    fun `Settings - Approvals reads the Bypass switch, and an older server has none`() {
        assertEquals(true, RememberedApprovalsState.from(json("""{"enabled":true,"rules":[],"hardLimitsInBypass":true}""")).hardLimitsInBypass)
        assertEquals(false, RememberedApprovalsState.from(json("""{"enabled":true,"rules":[],"hardLimitsInBypass":false}""")).hardLimitsInBypass)
        assertNull(RememberedApprovalsState.from(json("""{"enabled":true,"rules":[]}""")).hardLimitsInBypass)
    }
}
